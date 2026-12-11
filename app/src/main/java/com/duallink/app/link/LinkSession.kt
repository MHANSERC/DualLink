package com.duallink.app.link

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.os.SystemClock
import android.util.Log
import com.duallink.proto.Frame
import com.duallink.proto.FrameCodec
import com.duallink.proto.JsonFlat
import com.duallink.proto.Paths
import com.duallink.proto.ProtocolException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.OutputStream
import java.util.UUID

enum class LinkState { IDLE, LISTENING, CONNECTING, CONNECTED, RECONNECTING, ERROR }

private enum class Mode { NONE, SERVER, CLIENT }

/**
 * 一条自动重连的 RFCOMM 链路（方案 §5.4 可靠性机制 + §7.3 重连状态机）。
 *
 * 三个必须做对的点：
 *
 * 1. **单写者**：所有写进 Channel，只有一个协程真正写 socket。
 *    多线程并发写会让帧交错，接收端直接失步。
 *
 * 2. **心跳不能只看"有没有异常"**：蓝牙 socket 半死时 read 会一直阻塞不报错，
 *    只有靠「N 秒没收到任何字节」才能判定死亡（方案 §5.4）。
 *
 * 3. **重连要保留原角色**：客户端继续当客户端连同一个 MAC，服务端继续 accept。
 *    两边同时改角色会互相撞车，所以角色在 listen()/connect() 时就固定下来。
 */
class LinkSession(
    val adapter: BluetoothAdapter,
    private val onFrame: (Frame) -> Unit,
    private val onState: (LinkState, String) -> Unit,
) {

    companion object {
        const val TAG = "DualLink-Link"
        val UUID_LINK: UUID = UUID.fromString("6b1f0c2e-9a4d-4c8b-9f2a-1d3e5a7b9c01")
        const val SERVICE_NAME = "DualLink"

        /**
         * 方案 §5.4 写的是「2 分钟空闲发 ping，30 秒无响应判死」。
         * M0 阶段刻意缩短到 15s / 8s —— 否则验证一次要等两分钟，排查时根本没法用。
         * 正式版改回 120s / 30s。
         *
         * ⚠️ 两个值的关系必须是 TIMEOUT < IDLE 之外的「ping 之后再等 TIMEOUT」，
         * 不能直接拿「多久没收到数据」当判据 —— 否则 ping 还没发出去就先判死了。
         */
        const val HEARTBEAT_IDLE_MS = 15_000L
        const val HEARTBEAT_TIMEOUT_MS = 8_000L
        const val WATCHDOG_TICK_MS = 2_000L

        /** 方案 §5.4：1s → 2s → 4s → 8s → 16s → 32s（上限） */
        private val BACKOFF_MS = longArrayOf(1_000, 2_000, 4_000, 8_000, 16_000, 32_000)

        /**
         * 链路存活多久才算「连上了」。
         *
         * 只有维持到这个时长，退避计数才归零。之前的实现是在 attach() 里无条件清零，
         * 结果「socket 连上但握手后被应用层准入拒绝」的场景每次重连都从 1s 重来，
         * 两端陷入每秒一次的无限重连（实测 1s 一次，日志刷屏 + 耗电）。
         */
        private const val STABLE_RESET_MS = 10_000L
    }

    /** 应用层注入：返回 /hello 的 JSON 体。 */
    var helloProvider: (() -> String)? = null

    /** 收到对端 /hello。 */
    var onPeerHello: ((Map<String, Any?>) -> Unit)? = null

    /** 心跳往返延迟（毫秒）。 */
    var onHeartbeat: ((Long) -> Unit)? = null

    /** 链路建立后告知对端设备（用于持久化 MAC，供开机自启重连）。 */
    var onPeerDevice: ((BluetoothDevice) -> Unit)? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeQueue = Channel<ByteArray>(Channel.UNLIMITED)

    private var socket: BluetoothSocket? = null
    private var serverSocket: BluetoothServerSocket? = null
    private var output: OutputStream? = null

    private var loopJob: Job? = null
    private var writerJob: Job? = null
    private var readerJob: Job? = null
    private var watchdogJob: Job? = null

    private var mode: Mode = Mode.NONE
    private var peer: BluetoothDevice? = null

    @Volatile
    private var autoReconnect: Boolean = false

    @Volatile
    var state: LinkState = LinkState.IDLE
        private set

    @Volatile
    private var lastRxAt: Long = 0L

    @Volatile
    private var lastTxAt: Long = 0L

    @Volatile
    private var pingSentAt: Long = 0L

    private var attempt: Int = 0

    /** 本轮 socket 建立时刻，用于判定链路是否算「稳定」，0 表示当前没有活链路。 */
    @Volatile
    private var attachedAt: Long = 0L

    private fun now() = SystemClock.elapsedRealtime()

    private fun setState(s: LinkState, msg: String) {
        state = s
        Log.i(TAG, "[$s] $msg")
        onState(s, msg)
    }

    // ---------------------------------------------------------------- 对外

    fun listen() = startLoop(Mode.SERVER, null)

    fun connect(device: BluetoothDevice) = startLoop(Mode.CLIENT, device)

    fun send(path: String, body: ByteArray = ByteArray(0)) {
        if (state != LinkState.CONNECTED) {
            Log.w(TAG, "未连接，丢弃 $path")
            return
        }
        writeQueue.trySend(FrameCodec.encode(path, body))
    }

    fun sendText(path: String, text: String) = send(path, text.toByteArray())

    /** 用户主动断开：关掉自动重连。 */
    fun close() {
        autoReconnect = false
        loopJob?.cancel()
        loopJob = null
        teardown()
        setState(LinkState.IDLE, "已断开")
    }

    fun destroy() {
        close()
        scope.cancel()
    }

    // ---------------------------------------------------------------- 主循环

    private fun startLoop(m: Mode, p: BluetoothDevice?) {
        mode = m
        peer = p
        autoReconnect = true
        attempt = 0
        attachedAt = 0L
        loopJob?.cancel()
        loopJob = scope.launch { runLoop() }
    }

    private suspend fun runLoop() {
        while (autoReconnect) {
            // 服务端本轮是否真的接到过对端：接到过就说明监听本身是好的，
            // 断开后可以直接回去继续听，不必等退避。
            var servedPeer = false
            try {
                servedPeer = if (mode == Mode.SERVER) {
                    runServerOnce()
                } else {
                    runClientOnce()
                    true
                }
            } catch (t: Throwable) {
                if (autoReconnect) {
                    Log.w(TAG, "本轮连接失败：${t.javaClass.simpleName}: ${t.message}")
                }
            }

            if (!autoReconnect) break

            // 只有链路维持够久才把退避计数清零：握手通过后立刻被准入拒绝时，
            // 连接时长几乎为 0，退避继续往上涨，不会退化成每秒重连。
            if (attachedAt != 0L && now() - attachedAt >= STABLE_RESET_MS) attempt = 0
            attachedAt = 0L

            // 服务端接过对端后直接回到监听：拒绝陌生设备 / 对端正常断开都不该出现
            // 「断开，1s 后重连（第 1 次）」的空窗，监听状态本来就是随时可连。
            if (mode == Mode.SERVER && servedPeer) continue

            val wait = BACKOFF_MS[attempt.coerceAtMost(BACKOFF_MS.size - 1)]
            attempt++
            setState(LinkState.RECONNECTING, "断开，${wait / 1000}s 后重连（第 $attempt 次）")
            delay(wait)
        }
        setState(LinkState.IDLE, "已停止")
    }

    @SuppressLint("MissingPermission")
    private suspend fun runServerOnce(): Boolean {
        setState(LinkState.LISTENING, "等待对端连接…")
        val ss = adapter.listenUsingRfcommWithServiceRecord(SERVICE_NAME, UUID_LINK)
        serverSocket = ss
        val s = try {
            ss.accept()
        } finally {
            try { ss.close() } catch (_: Throwable) {}
            serverSocket = null
        }
        attach(s)
        awaitDisconnect()
        return true
    }

    @SuppressLint("MissingPermission")
    private suspend fun runClientOnce() {
        val d = peer ?: throw IllegalStateException("没有目标设备")
        setState(LinkState.CONNECTING, "正在连接 ${safeName(d)}…")
        try { adapter.cancelDiscovery() } catch (_: Throwable) {}

        val s = d.createRfcommSocketToServiceRecord(UUID_LINK)
        try {
            s.connect()
        } catch (t: Throwable) {
            try { s.close() } catch (_: Throwable) {}
            throw t
        }
        attach(s)
        awaitDisconnect()
    }

    private suspend fun awaitDisconnect() {
        // 读循环结束 = 链路断了（正常 EOF、异常、或被 watchdog 关掉）
        readerJob?.join()
    }

    // ---------------------------------------------------------------- 连接建立

    @SuppressLint("MissingPermission")
    private fun attach(s: BluetoothSocket) {
        socket = s
        output = BufferedOutputStream(s.outputStream)
        lastRxAt = now()
        lastTxAt = now()
        // 这里不再清零 attempt：只记录建立时刻，退避归零交给 runLoop 按存活时长判定，
        // 否则「连上即被准入拒绝」会让退避永远停在 1s。
        attachedAt = now()
        drainQueue()

        setState(LinkState.CONNECTED, "已连接：${safeName(s.remoteDevice)}")
        onPeerDevice?.invoke(s.remoteDevice)

        writerJob = scope.launch { writerLoop() }
        readerJob = scope.launch { readerLoop(s) }
        watchdogJob = scope.launch { watchdogLoop() }

        // 握手：交换 deviceId / 角色 / 方向配置 / capabilities
        helloProvider?.let { sendText(Paths.HELLO, it()) }
    }

    private suspend fun writerLoop() {
        try {
            for (bytes in writeQueue) {
                val out = output ?: break
                out.write(bytes)
                out.flush()
                lastTxAt = now()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "写失败：${t.message}")
            closeSocketQuietly()
        }
    }

    private suspend fun readerLoop(s: BluetoothSocket) {
        try {
            val input = BufferedInputStream(s.inputStream)
            while (true) {
                val frame = FrameCodec.read(input)
                lastRxAt = now()
                dispatch(frame)
            }
        } catch (e: ProtocolException) {
            // 方案 §5.4：失步不尝试恢复，直接关会话重连
            setState(LinkState.ERROR, "协议失步：${e.message}")
        } catch (t: Throwable) {
            // EOF / socket closed —— 正常断开路径，不当错误刷屏
            Log.i(TAG, "读循环结束：${t.javaClass.simpleName}: ${t.message}")
        } finally {
            closeSocketQuietly()
        }
    }

    private fun dispatch(frame: Frame) {
        when (frame.path) {
            // 传输层自己处理，不打扰应用层
            Paths.PING -> {
                Log.i(TAG, "收到 ping，回 pong")
                sendText(Paths.PONG, frame.bodyText())
            }

            Paths.PONG -> {
                // 只有 PONG 才清 pingSentAt —— 对端发来的 PING 不能算「我的 ping 有回应」，
                // 否则两边同时发心跳时 RTT 永远算不出来（实测踩过）。
                val rtt = if (pingSentAt > 0) now() - pingSentAt else -1L
                pingSentAt = 0
                if (rtt >= 0) {
                    Log.i(TAG, "心跳正常，RTT ${rtt}ms")
                    onHeartbeat?.invoke(rtt)
                }
            }

            Paths.HELLO -> {
                val map = runCatching { JsonFlat.decode(frame.bodyText()) }.getOrNull()
                if (map != null) onPeerHello?.invoke(map) else Log.w(TAG, "hello 解析失败")
            }

            else -> onFrame(frame)
        }
    }

    /**
     * 看门狗。蓝牙 socket 半死时 read() 会永久阻塞而不报错，
     * 所以必须靠心跳来探活。
     *
     * 判据是「**发了 ping 之后**多久没收到任何字节」，不是「多久没收到数据」——
     * 后者在空闲期会直接误杀（实测踩过：timeout 比 idle 短，ping 还没发就判死了）。
     */
    private suspend fun watchdogLoop() {
        while (state == LinkState.CONNECTED) {
            delay(WATCHDOG_TICK_MS)
            if (state != LinkState.CONNECTED) break

            val t = now()

            // ① 有待回应的 ping：收到了任何数据就说明链路活着，没收到就判死
            if (pingSentAt > 0) {
                if (lastRxAt > pingSentAt) {
                    pingSentAt = 0            // 对端有数据回来（可能 pong，也可能别的），链路正常
                } else if (t - pingSentAt > HEARTBEAT_TIMEOUT_MS) {
                    setState(
                        LinkState.ERROR,
                        "心跳超时：ping 后 ${(t - pingSentAt) / 1000}s 无响应，判定链路已死"
                    )
                    closeSocketQuietly()
                    break
                }
            }

            // ② 空闲够久且没有待回应的 ping → 主动探活
            if (pingSentAt == 0L && t - lastTxAt > HEARTBEAT_IDLE_MS) {
                pingSentAt = t
                sendText(Paths.PING, "")
                Log.i(TAG, "空闲 ${HEARTBEAT_IDLE_MS / 1000}s，发送心跳 ping")
            }
        }
    }

    // ---------------------------------------------------------------- 收尾

    /** 当前是否处于服务端（监听）模式。解除对端绑定时决定断开还是停听。 */
    val isServer: Boolean get() = mode == Mode.SERVER

    /**
     * 踢掉当前对端但保持自动重连 / 监听（应用层准入不通过时用）。
     * 与 close() 的区别：不动 autoReconnect，runLoop 会继续 accept 或重连。
     */
    fun dropPeer(reason: String) {
        setState(LinkState.ERROR, reason)
        closeSocketQuietly()
    }

    private fun drainQueue() {
        while (true) {
            if (writeQueue.tryReceive().isFailure) break
        }
    }

    private fun closeSocketQuietly() {
        try { socket?.close() } catch (_: Throwable) {}
        socket = null
        output = null
        writerJob?.cancel()
        watchdogJob?.cancel()
        writerJob = null
        watchdogJob = null
    }

    private fun teardown() {
        try { serverSocket?.close() } catch (_: Throwable) {}
        serverSocket = null
        closeSocketQuietly()
        readerJob?.cancel()
        readerJob = null
    }

    @SuppressLint("MissingPermission")
    private fun safeName(d: BluetoothDevice): String = try {
        d.name ?: d.address
    } catch (e: SecurityException) {
        "未知设备"
    }
}
