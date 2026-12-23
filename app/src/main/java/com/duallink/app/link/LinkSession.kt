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
import com.duallink.proto.FrameSequence
import com.duallink.proto.HandshakeCrypto
import com.duallink.proto.IdentityKey
import com.duallink.proto.Paths
import com.duallink.proto.ProtocolException
import com.duallink.proto.ReplayGuard
import com.duallink.proto.SessionNonce
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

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

        /**
         * 看门狗下一次睡眠时长（毫秒）—— 按「下一个到期时刻」算，替代固定 2s 轮询：
         * - 有待回应的 ping：睡到「ping 发出 + HEARTBEAT_TIMEOUT_MS」这个超时判定截止点；
         * - 空闲：睡到「最后一次发送 + HEARTBEAT_IDLE_MS」该发下一次 ping 的时刻。
         * 至少返回 1ms，避免 0 / 负值造成忙等；纯函数便于单测。
         */
        internal fun watchdogWaitMs(nowMs: Long, pingSentAtMs: Long, lastTxAtMs: Long): Long {
            val deadline = if (pingSentAtMs > 0L) {
                pingSentAtMs + HEARTBEAT_TIMEOUT_MS
            } else {
                lastTxAtMs + HEARTBEAT_IDLE_MS
            }
            return (deadline - nowMs).coerceAtLeast(1L)
        }

        /** 探针魔数：PING/PONG 体以它为前缀，避免解析到旧版本的空 body。 */
        const val PROBE_MAGIC = "D1"

        /**
         * 密钥确认超时（毫秒）：从 socket 接入到收到对端 AEAD 认证确认帧的窗口。
         * 正常双机握手 < 1s；超时说明对端没有本会话密钥（旧版对端 / 重放旧 hello / 假连接），
         * 直接判失败断开，不进入 CONNECTED、不写信任与绑定。
         */
        const val HANDSHAKE_CONFIRM_TIMEOUT_MS = 6_000L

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

    /** 收到对端 /hello（原文 JSON，由应用层解析、验签并在通过后调用 [establishCrypto]）。 */
    var onPeerHello: ((String) -> Unit)? = null

    /**
     * 收到对端 AEAD 认证确认帧（密钥确认通过）、即将/已经进入 CONNECTED 后回调。
     * 应用层在这个阶段才落定对端身份绑定、对端状态并触发同步，防止重放 hello 造成假连接副作用。
     */
    var onHandshakeConfirmed: (() -> Unit)? = null

    /** 心跳往返延迟（毫秒）。 */
    var onHeartbeat: ((Long) -> Unit)? = null

    /** 链路建立后告知对端设备（用于持久化 MAC，供开机自启重连）。 */
    var onPeerDevice: ((BluetoothDevice) -> Unit)? = null

    /**
     * 本次链路对端的设备名（蓝牙名），连接建立时写入，断链后保留。
     *
     * 蓝牙名只在连接期拿得到：断链后本机不一定还持有这台设备的 BluetoothDevice 对象，
     * 首页「对端绑定」卡片想显示「绑的是哪台」就只能靠这个值（由应用层转存）。
     */
    var peerDeviceName: String = ""
        private set

    /**
     * K-05：本机 deviceId 注入点。
     *
     * 不放进构造参数是为了保持最小侵入 —— 传输层原本不认识应用层身份，
     * 也不该为此改动所有构造调用点。由 LinkService 在装配时注入。
     */
    var localDeviceIdProvider: (() -> String)? = null

    /**
     * V3（C 档）：本机身份密钥注入点（AndroidKeyStore 托管）。
     *
     * 握手摘要需要双方的 `idPub`，本端这一半由它提供；为空 / 取不到时 [establishCrypto] 直接失败。
     */
    var localIdentityProvider: (() -> IdentityKey?)? = null

    /** K-05：发送侧 seq / nonce 发生器（§7.7.2）。 */
    private val sequence = FrameSequence()

    /** K-05：接收侧重放 / 乱序防护（§7.7.2）。 */
    private val replayGuard = ReplayGuard()

    /**
     * V3（C 档）：当前会话的密钥对（HMAC + AEAD），null = 尚未协商完成（只允许收发明文 /hello）。
     *
     * 由 P-256 临时 ECDH 共享秘密 + 握手摘要经 HKDF-SHA256 派生（[HandshakeCrypto.deriveSession]），
     * 不落盘、断链即弃；整对象一次赋值，读路径取一次快照，不会读到「HMAC 已换、AEAD 还没换」的中间态。
     */
    @Volatile
    private var sessionKeys: HandshakeCrypto.SessionKeys? = null

    /** 密钥确认是否完成（收到对端 `/hs/confirm`）。仅传输线程读写；控制是否进入 CONNECTED。 */
    @Volatile
    private var handshakeConfirmed: Boolean = false

    /**
     * hello v5：最终会话密钥是否已建立（`/hello/auth` 验签通过、[establishCrypto] 成功）。
     * 为 false 时 [sessionKeys] 即使非空也只是「信封密钥」，只能收发 `/hello/auth`。
     */
    @Volatile
    private var finalKeysEstablished: Boolean = false

    /** hello v5：对端明文 `/hello` 信封（收到后记下，供认证帧校验与信封密钥派生）。 */
    private class PeerEnvelope(val nonce: String, val ephSpki: ByteArray)

    @Volatile
    private var peerEnvelope: PeerEnvelope? = null

    /** hello v5：本端完整声明 JSON（buildHello 生成），收到对端信封后加密作为 `/hello/auth` 发出。 */
    @Volatile
    private var pendingLocalHelloJson: String? = null

    /** 握手确认超时任务：进入 CONNECTED 或断链时取消。 */
    private var handshakeTimeoutJob: Job? = null

    /**
     * V3（C 档）：本轮 socket 的临时 ECDH 密钥对（每次 [attach] 重新生成，断链即弃）。
     * 公钥随本端 /hello 的 `eph` 发出；私钥只在内存，用于与对端临时公钥算共享秘密。
     */
    @Volatile
    private var ephemeral: HandshakeCrypto.EphemeralKeyPair? = null

    /**
     * v1.1 B1：本会话的随机 nonce（32 位小写 hex）。
     *
     * 每次 [attach] 新 socket 时重新生成，随本端 /hello 的 `nonce` 字段发给对端，
     * 并混入会话密钥派生：上个会话抓到的合法帧在新会话密钥下 HMAC 不匹配，重放直接作废。
     * 只对端可见（已配对链路），不是秘密；但绝不能在会话中途重算，否则两端密钥对不上。
     */
    @Volatile
    private var sessionNonce: String = ""

    /** 只读暴露给应用层组 /hello（[com.duallink.app.link.LinkHub.buildHello]）。 */
    val localSessionNonce: String get() = sessionNonce

    /** V3：本会话临时 ECDH 公钥（SPKI）；尚未生成时为空数组。供 /hello 的 `eph` 字段签名与发送。 */
    val localEphemeralSpki: ByteArray
        get() = ephemeral?.publicKeySpki ?: ByteArray(0)

    /** V3：本会话临时 ECDH 公钥（标准 Base64），供 /hello 的 `eph` 字段。 */
    val localEphemeralBase64: String
        get() = ephemeral?.publicKeyBase64.orEmpty()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeQueue = Channel<ByteArray>(Channel.UNLIMITED)

    /**
     * writer 唤醒信号。只用于叫醒 writer，不复用 writeQueue ——
     * 这样 writer 可以在锁内 tryReceive 取帧，不留「已出队但还没写出」的在途窗口。
     */
    private val writeSignal = Channel<Unit>(Channel.CONFLATED)

    /** 是否有帧已出队、正在写 socket。只在 pipeLock 内读写。 */
    private var frameInFlight = false

    /**
     * 写管道锁：socket 永远是单写者通道。
     * 心跳回包直写会绕过写队列，必须与 writerLoop 互斥，否则两帧交错、对端直接失步。
     */
    private val pipeLock = ReentrantLock()

    private var socket: BluetoothSocket? = null
    private var serverSocket: BluetoothServerSocket? = null
    private var output: OutputStream? = null

    private var loopJob: Job? = null
    private var writerJob: Job? = null
    private var readerJob: Job? = null
    private var watchdogJob: Job? = null

    /**
     * 看门狗提前唤醒信号（CONFLATED，多次 PONG 只保留一次）。
     * 收到 PONG 时 dispatch 清掉 pingSentAt 并投递信号，让看门狗不必睡满心跳超时窗口。
     */
    private val watchdogWake = Channel<Unit>(Channel.CONFLATED)

    /**
     * 退避等待的提前唤醒信号（蓝牙重新打开 / 对端 ACL 恢复）：由 [requestReconnectNow] 投递，
     * 让 runLoop 不必等完当前退避（最长 32 秒）就立刻重试。
     */
    private val reconnectWake = Channel<Unit>(Channel.CONFLATED)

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

    /**
     * 发一帧。
     *
     * @return true = 已入写队列；false = 丢弃（未连接 / V3 会话密钥未就绪 / 写队列已关闭）。
     *         调用方需要「真的发出去了」语义时应检查返回值（如音乐指令要提示用户没发出去）。
     */
    fun send(path: String, body: ByteArray = ByteArray(0)): Boolean {
        // 握手期（socket 已连、密钥确认未完成）只允许发握手帧：/hello（明文）、
        // /hello/auth（信封密钥加密的完整声明）与 /hs/confirm（最终密钥加密的确认）。
        // 业务帧在确认完成前一律丢弃，应用层也还没收到 CONNECTED 回调，本就不该有业务发送。
        val isHandshakePath = path == Paths.HELLO || path == Paths.HELLO_AUTH || path == Paths.HS_CONFIRM
        val handshaking = state == LinkState.CONNECTING && isHandshakePath
        if (state != LinkState.CONNECTED && !handshaking) {
            Log.w(TAG, "未连接，丢弃 $path")
            return false
        }
        // /hello 是唯一明文帧（v5 最小信封），其余一律加密 + HMAC；密钥未就绪时丢弃。
        val isHello = path == Paths.HELLO
        val k = if (isHello) null else sessionKeys
        if (!isHello && k == null) {
            Log.w(TAG, "会话密钥未就绪，丢弃 $path（等握手密钥协商完成）")
            return false
        }
        return pipeLock.withLock {
            val frame = FrameCodec.encode(
                path = path,
                body = body,
                seq = sequence.nextSeq(),
                nonce = sequence.nextNonce(),
                hmacKey = k?.hmacKey,
                aeadKey = k?.aeadKey,
            )
            if (writeQueue.trySend(frame).isSuccess) {
                writeSignal.trySend(Unit)
                true
            } else {
                Log.w(TAG, "写队列已关闭，丢弃 $path")
                false
            }
        }
    }

    fun sendText(path: String, text: String): Boolean = send(path, text.toByteArray())

    /**
     * V4（hello v4）：收到对端 /hello 且应用层验签 / TOFU 预检通过后，建立本会话的两把密钥。
     *
     * 共享秘密 = ECDH(本端临时私钥, 对端临时公钥)；以**双方完整握手指纹**（全部签名字段的
     * SHA-256）排序拼接为 salt 走 HKDF-SHA256，派生 `hmacKey`（帧尾 HMAC）与 `aeadKey`
     * （AES-256-GCM）。本端 nonce / 临时密钥每次 [attach] 重新生成；对端声明来自其 /hello。
     *
     * 成功后立刻在写队列入一帧加密的 [Paths.HS_CONFIRM]（body = 对端 hello 里的会话 nonce）；
     * 只有收到对端同等的确认帧，才进入 CONNECTED（见 [onHandshakeConfirmFrame]）。
     *
     * 任一侧字段缺失 / 非法 / 与本端会话状态不符一律返回 false，绝不退回静态派生；
     * 调用方（LinkHub）必须据此断开链路。
     *
     * @return true = 密钥就绪且确认帧已入队；false = 协商失败（参数非法 / 本端临时密钥或身份密钥缺失）
     */
    fun establishCrypto(
        localClaims: HandshakeCrypto.HelloClaims,
        peerClaims: HandshakeCrypto.HelloClaims,
    ): Boolean {
        val mine = localDeviceIdProvider?.invoke().orEmpty().trim()
        val myNonce = sessionNonce
        val localEph = ephemeral
        val localIdPub = localIdentityProvider?.invoke()?.publicKeySpki
        val env = peerEnvelope
        val ok = localEph != null && mine.isNotEmpty() &&
            !finalKeysEstablished &&
            localClaims.version == HandshakeCrypto.HELLO_VERSION &&
            peerClaims.version == HandshakeCrypto.HELLO_VERSION &&
            localClaims.deviceId.trim() == mine &&
            localClaims.nonce == myNonce &&
            localClaims.ephSpki.contentEquals(localEph.publicKeySpki) &&
            localIdPub != null && localClaims.idPubSpki.contentEquals(localIdPub) &&
            peerClaims.deviceId.trim().isNotEmpty() &&
            SessionNonce.isValid(peerClaims.nonce) &&
            HandshakeCrypto.isValidPublicKey(peerClaims.ephSpki) &&
            HandshakeCrypto.isValidPublicKey(peerClaims.idPubSpki) &&
            // hello v5：加密的 /hello/auth 声明必须与本轮明文信封一致（nonce 与临时公钥）
            env != null &&
            peerClaims.nonce == env.nonce &&
            peerClaims.ephSpki.contentEquals(env.ephSpki)
        if (!ok) {
            Log.w(
                TAG,
                "会话密钥协商失败：本机 deviceId=${maskId(mine)} 对端=${maskId(peerClaims.deviceId)} " +
                    "本端/对端 nonce ${myNonce.length}/${peerClaims.nonce.length} 位 " +
                    "本端临时密钥=${localEph != null} 身份公钥=${localIdPub != null} 信封=${env != null}"
            )
            return false
        }
        val keys = try {
            HandshakeCrypto.deriveSession(localEph!!, localClaims, peerClaims)
        } catch (e: Exception) {
            Log.w(TAG, "会话密钥协商失败：${e.javaClass.simpleName}: ${e.message}")
            return false
        }
        sessionKeys = keys
        finalKeysEstablished = true
        Log.i(
            TAG,
            "会话密钥已建立｜本机 ${maskId(mine)}｜对端 ${maskId(peerClaims.deviceId)}｜" +
                "P-256 ECDH + HKDF（协议 V3 / hello v5）"
        )
        // 密钥确认：发一帧最终密钥加密的帧，body 回显**对端 hello 里的会话 nonce**（对端收到时
        // 正好等于它自己的 sessionNonce）；对端必须能解出并回发同等的帧。
        if (!sendText(Paths.HS_CONFIRM, peerClaims.nonce)) {
            Log.w(TAG, "握手确认帧入队失败")
        }
        return true
    }

    /** K-05（§K-12）：日志只露前 6 位，不写完整 deviceId。 */
    private fun maskId(id: String): String =
        if (id.isEmpty()) "(空)" else if (id.length <= 6) "$id…" else "${id.take(6)}…"

    // ---------------------------------------------------------------- 调试注入（#36）

    /** #36 用：上一次注入的原始字节，供「重放」用例原样重发。 */
    private var lastInjected: ByteArray? = null

    /**
     * 【仅调试】攻击帧注入：在存活链路上直写构造好的帧，验证对端帧级防护（#36）。
     *
     * 入口在 [LinkService] 侧用 debuggable 判定拦住，release 构建拿不到调用路径；
     * 本方法不参与业务逻辑，也不改变 [send] 的序号分配规则 —— 只有「合法帧」用例会
     * 消耗一个真实序号，其余用例故意用重号 / 旧号 / 坏 HMAC。
     *
     * @param kind valid / replay / stale / noauth / badhmac
     */
    fun injectAttack(kind: String): String {
        val k = sessionKeys
        if (state != LinkState.CONNECTED || k == null) {
            Log.w(TAG, "注入跳过：链路未就绪（state=$state，密钥=${k != null}）")
            return "跳过：链路未就绪"
        }
        val key = k.hmacKey
        val aead = k.aeadKey
        // 探针体给真实 T1，对端才会走 replyPong 分支，日志可观测
        val probeBody = "$PROBE_MAGIC|${SystemClock.elapsedRealtimeNanos()}|0|0"
        val result = when (kind) {
            "valid" -> {
                val bytes = FrameCodec.encode(
                    path = Paths.PING,
                    body = probeBody.toByteArray(),
                    seq = sequence.nextSeq(),
                    nonce = sequence.nextNonce(),
                    hmacKey = key,
                    aeadKey = aead,
                )
                lastInjected = bytes
                if (rawWrite(bytes)) "已注入合法帧（${bytes.size}B）" else "写失败"
            }

            "replay" -> {
                val base = lastInjected
                if (base == null) "跳过：没有可重放的帧（先执行 valid）"
                else if (rawWrite(base)) "已原样重放上一帧（${base.size}B）" else "写失败"
            }

            "stale" -> {
                // seq 固定为 1，且不推进 sequence —— 对端 lastSeq 早已大于 1，必被拒
                val bytes = FrameCodec.encode(
                    path = Paths.PING,
                    body = probeBody.toByteArray(),
                    seq = 1,
                    nonce = sequence.nextNonce(),
                    hmacKey = key,
                    aeadKey = aead,
                )
                if (rawWrite(bytes)) "已注入 seq 回退帧（seq=1）" else "写失败"
            }

            "noauth" -> {
                // 不带 HMAC、不加密的明文帧：模拟链路上的第三方明文注入（协议 V3 必拒）
                val bytes = FrameCodec.encode(
                    path = Paths.PING,
                    body = probeBody.toByteArray(),
                    seq = sequence.nextSeq(),
                    nonce = sequence.nextNonce(),
                    hmacKey = null,
                    aeadKey = null,
                )
                if (rawWrite(bytes)) "已注入明文未认证帧" else "写失败"
            }

            "badhmac" -> {
                // 帧结构完整、HMAC 尾部翻转一个字节：模拟篡改
                val bytes = FrameCodec.encode(
                    path = Paths.PING,
                    body = probeBody.toByteArray(),
                    seq = sequence.nextSeq(),
                    nonce = sequence.nextNonce(),
                    hmacKey = key,
                    aeadKey = aead,
                )
                bytes[bytes.size - 1] = (bytes[bytes.size - 1].toInt() xor 0xFF).toByte()
                if (rawWrite(bytes)) "已注入 HMAC 篡改帧" else "写失败"
            }

            "tamperbody" -> {
                // 只翻 body 首字节、HMAC 保持原值：用来区分「HMAC 覆盖 body」与「只覆盖头部」
                val bytes = FrameCodec.encode(
                    path = Paths.PING,
                    body = probeBody.toByteArray(),
                    seq = sequence.nextSeq(),
                    nonce = sequence.nextNonce(),
                    hmacKey = key,
                    aeadKey = aead,
                )
                val bodyOffset = FrameCodec.HEADER_SIZE + Paths.PING.length
                bytes[bodyOffset] = (bytes[bodyOffset].toInt() xor 0xFF).toByte()
                if (rawWrite(bytes)) "已注入 body 篡改帧（body@$bodyOffset，HMAC 未同步）" else "写失败"
            }

            else -> "未知类型：$kind"
        }
        Log.i(TAG, "调试注入[$kind]：$result")
        return result
    }

    /** 绕过写队列直写 socket，与 writerLoop 共用 pipeLock，保证不产生帧交错。 */
    private fun rawWrite(bytes: ByteArray): Boolean {
        pipeLock.withLock {
            val out = output ?: return false
            try {
                out.write(bytes)
                out.flush()
                lastTxAt = now()
            } catch (e: IOException) {
                Log.w(TAG, "注入写失败：${e.message}")
                return false
            }
        }
        return true
    }

    /** 用户主动断开：关掉自动重连。 */
    fun close() {
        autoReconnect = false
        loopJob?.cancel()
        loopJob = null
        teardown()
        setState(LinkState.IDLE, "已断开")
    }

    /**
     * 蓝牙恢复 / 对端 ACL 回来时由服务层调用：唤醒 runLoop 的退避等待，立刻重试一次。
     * 只在重连等待窗口生效；平时投递的信号会在下次等待前清掉，不影响正常节奏。
     */
    fun requestReconnectNow() {
        reconnectWake.trySend(Unit)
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
            // 清掉进入等待前残留的唤醒信号，再等「退避到点」或「蓝牙/ACL 恢复唤醒」
            while (reconnectWake.tryReceive().isSuccess) {}
            val woken = withTimeoutOrNull(wait) { reconnectWake.receive() } != null
            if (woken) {
                // 蓝牙重新打开 / 对端 ACL 回来时不必等满退避（最长 32s），立即重试并重置退避档位
                attempt = 0
                Log.i(TAG, "蓝牙/链路恢复，跳过退避立即重连")
            }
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

        // V3（C 档）：新 socket = 新会话。旧密钥、旧临时密钥、旧序号、旧重放窗口、旧会话 nonce
        // 一律作废，否则重连后对端会用新密钥收到的帧被判「序号回退」而整批丢弃。
        // 临时 ECDH 密钥对与会话 nonce 每次新会话重新生成：上个会话抓到的帧在新密钥下作废。
        sessionKeys = null
        finalKeysEstablished = false
        peerEnvelope = null
        pendingLocalHelloJson = null
        handshakeConfirmed = false
        handshakeTimeoutJob?.cancel()
        handshakeTimeoutJob = null
        ephemeral = runCatching { HandshakeCrypto.generateEphemeral() }
            .onFailure { Log.w(TAG, "本会话临时 ECDH 密钥生成失败：${it.javaClass.simpleName}: ${it.message}") }
            .getOrNull()
        sessionNonce = SessionNonce.generate()
        sequence.reset()
        replayGuard.reset()

        // 对端设备名留一份给应用层：首页「对端绑定」卡片显示「绑的是哪台」靠它
        // （safeName 已兜住没授权时的 SecurityException，不会为空）
        peerDeviceName = safeName(s.remoteDevice)
        // V4：socket 接通先算 CONNECTING；/hello 验签、ECDH 派生、且收到对端加密确认帧后
        // 才 setState(CONNECTED)。重放旧 hello 的攻击者拿不出确认帧，不会产生「已连接」状态，
        // 也不会触发模块广播 / 对账同步 / 信任落盘。
        setState(LinkState.CONNECTING, "已连上，等待握手确认：$peerDeviceName")
        onPeerDevice?.invoke(s.remoteDevice)

        // hello v5：先生成本端完整声明（buildHello 签名）缓存，明文 /hello 只发最小信封
        // （v / nonce / eph）；收到对端信封、派生出信封密钥后，再把完整声明作为
        // /hello/auth 加密发出。明文里不再出现 deviceId、身份公钥、角色与配置。
        val fullHello = helloProvider?.invoke()
        pendingLocalHelloJson = fullHello
        if (fullHello == null) Log.w(TAG, "helloProvider 为空，无法发送 /hello/auth")
        val envelopeJson = HandshakeCrypto.encodeHelloEnvelope(
            HandshakeCrypto.HELLO_VERSION,
            sessionNonce,
            localEphemeralSpki,
        )
        // 握手帧先入写队列、再启动读循环：线上顺序保证 /hello（seq=1）先于任何加密帧。
        sendText(Paths.HELLO, envelopeJson)

        writerJob = scope.launch { writerLoop() }
        readerJob = scope.launch { readerLoop(s) }
        // 确认超时：到点仍在 CONNECTING → 对端没有本会话密钥（重放 old hello / 旧版 / 假连接）
        handshakeTimeoutJob = scope.launch {
            delay(HANDSHAKE_CONFIRM_TIMEOUT_MS)
            if (!handshakeConfirmed && state == LinkState.CONNECTING) {
                setState(
                    LinkState.ERROR,
                    "握手超时：${HANDSHAKE_CONFIRM_TIMEOUT_MS / 1000}s 内未收到对端加密确认帧"
                )
                closeSocketQuietly()
            }
        }
    }

    private suspend fun writerLoop() {
        try {
            while (true) {
                // 出队必须在锁内：出队即置在途标记，pong 直写才不会插到在途帧前面。
                val bytes = pipeLock.withLock {
                    writeQueue.tryReceive().getOrNull()?.also { frameInFlight = true }
                }
                if (bytes != null) {
                    var stopped = false
                    pipeLock.withLock {
                        val out = output
                        if (out == null) {
                            stopped = true
                        } else {
                            out.write(bytes)
                            out.flush()
                            lastTxAt = now()
                        }
                        frameInFlight = false
                    }
                    if (stopped) break
                    continue
                }
                // 队列已空：挂起等信号。CONFLATED 信号保证 send 抢在挂起前触发也不会丢。
                if (writeSignal.receiveCatching().isFailure) break
            }
        } catch (t: Throwable) {
            if (isExpectedWriteClose(t)) {
                // 断链/关闭 socket 时写循环被取消或流关闭属预期，不再刷 W 级告警
                Log.d(TAG, "写循环结束（链路已断开）：${t.javaClass.simpleName}: ${t.message}")
            } else {
                Log.w(TAG, "写失败：${t.javaClass.simpleName}: ${t.message}")
            }
            // 写失败退出时必须清在途标记，否则 replyPong 会永久走队列回退分支。
            pipeLock.withLock { frameInFlight = false }
            closeSocketQuietly()
        }
    }

    /** 断链收尾阶段的写失败（job 取消 / socket 关闭）不算异常，只降级到 debug 日志。 */
    private fun isExpectedWriteClose(t: Throwable): Boolean {
        if (state != LinkState.CONNECTED) return true
        val name = t.javaClass.simpleName
        val msg = t.message.orEmpty()
        return name.contains("Cancellation") ||
            msg.contains("cancel", ignoreCase = true) ||
            msg.contains("closed", ignoreCase = true) ||
            msg.contains("Broken pipe", ignoreCase = true)
    }

    private suspend fun readerLoop(s: BluetoothSocket) {
        try {
            val input = BufferedInputStream(s.inputStream)
            while (true) {
                // 每轮取当前密钥快照：/hello 到达前是 null（只能读明文 hello），
                // 应用层验签通过、establishCrypto() 之后才要求 AUTH + ENCRYPTED 位。
                val k = sessionKeys
                val frame = FrameCodec.read(input, k?.hmacKey, k?.aeadKey)
                // 读到完整一帧才更新存活时间：半帧卡住不能算「链路活着」。
                lastRxAt = now()

                // V3（C 档）：非 /hello 的帧必须同时带有效 HMAC 且载荷加密 —— 否则就是链路上的
                // 第三方明文注入（或旧版对端）。按协议失步走关会话重连。
                if (frame.path != Paths.HELLO && (!frame.isAuthenticated || !frame.isEncrypted)) {
                    throw ProtocolException(
                        "收到未认证或未加密帧 ${frame.path}（协议 V3 要求业务帧加密并带 HMAC）"
                    )
                }

                // K-05：重放 / 乱序帧只丢弃本帧，不关会话 —— 关会话等于给攻击者
                // 一个「发旧帧就能把链路踢断」的免费拒绝服务入口。
                if (!replayGuard.accept(frame.seq, frame.nonce)) {
                    Log.w(TAG, "丢弃重放/陈旧帧 ${frame.path}（seq=${frame.seq}）")
                    continue
                }

                // hello v5：信封阶段（只有信封密钥、身份尚未验签）只接受 /hello 与 /hello/auth，
                // 防止能算出信封密钥的在途攻击者在认证完成前注入业务帧。
                if (!finalKeysEstablished &&
                    frame.path != Paths.HELLO && frame.path != Paths.HELLO_AUTH
                ) {
                    throw ProtocolException("握手认证完成前收到非握手帧 ${frame.path}")
                }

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
                replyPong(frame.bodyText())
            }

            Paths.PONG -> {
                // 探针 T4 取在解析前，尽量贴近真实收到时刻
                val t4 = SystemClock.elapsedRealtimeNanos()
                // 只有 PONG 才清 pingSentAt —— 对端发来的 PING 不能算「我的 ping 有回应」，
                // 否则两边同时发心跳时 RTT 永远算不出来（实测踩过）。
                val hadPing = pingSentAt > 0
                val rtt = if (hadPing) now() - pingSentAt else -1L
                pingSentAt = 0
                // 有待回应 ping 时提前叫醒看门狗重算下一次唤醒时刻（正常心跳周期里省掉 8s 窗口唤醒）
                if (hadPing) watchdogWake.trySend(Unit)
                logProbe(frame.bodyText(), t4)
                if (rtt >= 0) {
                    Log.i(TAG, "心跳正常，RTT ${rtt}ms")
                    onHeartbeat?.invoke(rtt)
                }
            }

            Paths.HELLO -> onHelloEnvelope(frame.bodyText())
            Paths.HELLO_AUTH -> onHelloAuth(frame.bodyText())

            // hello v5 密钥确认：只有这帧（AEAD + HMAC 验证通过）才把连接从 CONNECTING 升到 CONNECTED。
            Paths.HS_CONFIRM -> onHandshakeConfirmFrame(frame)

            else -> onFrame(frame)
        }
    }

    /**
     * 处理对端明文 `/hello` 最小信封（v5）：只含 v / nonce / 临时公钥。
     *
     * 派生信封密钥（ECDH 临时密钥 + 双方 nonce/eph 摘要）后，把本端完整声明作为
     * `/hello/auth` 加密发出；此时身份尚未认证，所以信封阶段只允许这两类握手帧。
     */
    private fun onHelloEnvelope(raw: String) {
        if (peerEnvelope != null) {
            Log.w(TAG, "忽略重复 / 重放的 hello 信封")
            return
        }
        val env = HandshakeCrypto.parseHelloEnvelope(raw)
        if (env == null || env.version != HandshakeCrypto.HELLO_VERSION ||
            !SessionNonce.isValid(env.nonce) ||
            !HandshakeCrypto.isValidPublicKey(env.ephSpki)
        ) {
            Log.w(TAG, "对端 /hello 信封非法或版本不匹配")
            setState(LinkState.ERROR, "对端 /hello 非法或版本不匹配（双端需同版本），已断开")
            closeSocketQuietly()
            return
        }
        val localEph = ephemeral
        if (localEph == null || !SessionNonce.isValid(sessionNonce)) {
            Log.w(TAG, "本端临时密钥/nonce 未就绪，无法派生信封密钥")
            setState(LinkState.ERROR, "本端握手密钥未就绪，已断开")
            closeSocketQuietly()
            return
        }
        val envKeys = try {
            HandshakeCrypto.deriveEnvelopeKeys(localEph, sessionNonce, env.nonce, env.ephSpki)
        } catch (e: Exception) {
            Log.w(TAG, "信封密钥派生失败：${e.javaClass.simpleName}: ${e.message}")
            setState(LinkState.ERROR, "握手信封密钥协商失败，已断开")
            closeSocketQuietly()
            return
        }
        peerEnvelope = PeerEnvelope(env.nonce, env.ephSpki)
        sessionKeys = envKeys
        val authJson = pendingLocalHelloJson
        if (authJson.isNullOrEmpty()) {
            Log.w(TAG, "本端 /hello/auth 声明缺失")
            setState(LinkState.ERROR, "本端握手声明缺失，已断开")
            closeSocketQuietly()
            return
        }
        if (!sendText(Paths.HELLO_AUTH, authJson)) {
            Log.w(TAG, "握手认证帧入队失败")
        }
    }

    /** 处理信封密钥加密的 `/hello/auth`：应用层验签 / TOFU 并通过后派生最终会话密钥。 */
    private fun onHelloAuth(raw: String) {
        if (peerEnvelope == null || finalKeysEstablished || handshakeConfirmed) {
            Log.w(TAG, "忽略重复 / 重放的 /hello/auth")
            return
        }
        if (raw.isEmpty()) {
            Log.w(TAG, "对端 /hello/auth 为空，断开")
            setState(LinkState.ERROR, "对端握手认证帧为空，已断开")
            closeSocketQuietly()
            return
        }
        onPeerHello?.invoke(raw)
    }

    /**
     * 处理对端加密确认帧 `/hs/confirm`。
     *
     * 读循环已经验过 HMAC + AEAD，能送到这里说明对端确实派生了同一套会话密钥
     * （即同时知道双方本轮 nonce 与临时公钥）。重放旧 hello 的攻击者算不出密钥，
     * 伪造不出这一帧，会话在超时前不会进入 CONNECTED、也不会触发应用层落定状态。
     */
    private fun onHandshakeConfirmFrame(frame: Frame) {
        if (handshakeConfirmed) return
        if (!finalKeysEstablished || sessionKeys == null) {
            Log.w(TAG, "握手确认帧到达但最终会话密钥未就绪，忽略")
            return
        }
        val expected = sessionNonce
        if (expected.isEmpty() || frame.bodyText() != expected) {
            Log.w(TAG, "握手确认帧内容与本端会话 nonce 不符，断开")
            setState(LinkState.ERROR, "握手确认帧内容不匹配，已断开")
            closeSocketQuietly()
            return
        }
        handshakeConfirmed = true
        handshakeTimeoutJob?.cancel()
        handshakeTimeoutJob = null
        setState(LinkState.CONNECTED, "已连接：$peerDeviceName")
        if (state != LinkState.CONNECTED) return
        // 应用层落定对端身份绑定、对端角色/方向并触发首次同步（见 LinkHub.onHandshakeConfirmed）
        onHandshakeConfirmed?.invoke()
        if (state == LinkState.CONNECTED) {
            watchdogJob?.cancel()
            watchdogJob = scope.launch { watchdogLoop() }
        }
    }

    /**
     * 心跳探针：PING 体带本端 T1（elapsedRealtimeNanos），占位字段留给对端填 T2/T3。
     *
     * 只解算 RTT（T4 - T1）：两个时间戳都在本端同一时钟上取，差值可靠。
     *
     * 阶段三 #37 收敛：原先按 NTP 四时间戳法再拆 offset / 上行 / 下行，结论不成立 ——
     * 两端 elapsedRealtimeNanos 是各自开机后的单调时钟，基准差不是「被 offset 吸收」，
     * 而是整体冲进 offset（实测日志出现 偏移 ≈ ±5.88×10⁸ms，上行恒等于下行）。
     * 没有共享时钟源时单向延迟不可拆，故探针只保留 RTT。
     * PONG 体仍按 4 段回填 T2/T3，仅为兼容升级期旧版本对端自解算，本端不再解读。
     */
    private fun probePingBody(): String = "$PROBE_MAGIC|${SystemClock.elapsedRealtimeNanos()}|0|0"

    /** 从 ping 体取 T1；对端未升级（空 body / 格式不符）返回 -1。 */
    private fun parseProbeT1(body: String): Long {
        val parts = body.split('|')
        if (parts.size != 4 || parts[0] != PROBE_MAGIC) return -1L
        return parts[1].toLongOrNull() ?: -1L
    }

    /**
     * 收到 PONG 时只解算 RTT 并打印（阶段三 #37：单向延迟不可拆，不再输出上行/下行/偏移）；
     * 体格式不符直接跳过（兼容旧 body）。
     */
    private fun logProbe(body: String, t4: Long) {
        val parts = body.split('|')
        if (parts.size != 4 || parts[0] != PROBE_MAGIC) return
        val t1 = parts[1].toLongOrNull() ?: return
        if (t1 <= 0L) return
        val rtt = (t4 - t1).toDouble()
        Log.i(TAG, "探针 RTT %.0fms".format(rtt / 1e6))
    }

    /**
     * 心跳回包直写（性能优化 A）。
     *
     * 原路径是 PING → sendText → writeQueue → writer 协程调度 → socket，
     * 回包耗时里多出来的就是「投递 + 唤醒协程」这一段（阶段三 #37 后不再用单向延迟下结论）。
     * 这里在 reader 线程上直接写进 socket，省掉队列与调度。
     *
     * 两个前提缺一不可，否则退回写队列：
     * 1. 写队列为空 —— seq 是随帧单调递增的，对端 ReplayGuard 严格拒绝序号回退。
     *    队列有积压时插队直写，直写的 seq 更大却先落 socket，后面那些小 seq 帧会被对端全部丢弃。
     * 2. 持有 pipeLock —— socket 是单写者通道，必须与 writerLoop 互斥。
     */
    private fun replyPong(body: String) {
        // V3：非 /hello 帧一律加密 + HMAC，密钥未就绪时不能发明文 pong
        val keys = sessionKeys
        if (keys == null) {
            Log.w(TAG, "会话密钥未就绪，丢弃 pong")
            return
        }
        val t1 = parseProbeT1(body)
        val t2 = SystemClock.elapsedRealtimeNanos()
        pipeLock.withLock {
            val out = output
            if (out != null && writeQueue.isEmpty && !frameInFlight) {
                try {
                    val t3 = SystemClock.elapsedRealtimeNanos()
                    val pongBody = if (t1 >= 0L) "$PROBE_MAGIC|$t1|$t2|$t3" else ""
                    out.write(
                        FrameCodec.encode(
                            path = Paths.PONG,
                            body = pongBody.toByteArray(),
                            seq = sequence.nextSeq(),
                            nonce = sequence.nextNonce(),
                            hmacKey = keys.hmacKey,
                            aeadKey = keys.aeadKey,
                        )
                    )
                    out.flush()
                    lastTxAt = now()
                    Log.i(TAG, "收到 ping，直写 pong（绕过写队列）")
                    return@withLock
                } catch (t: Throwable) {
                    // 已写进 socket 的字节无法回滚，链路已污染，按写失败处理。
                    Log.w(TAG, "pong 直写失败：${t.message}")
                    closeSocketQuietly()
                    return@withLock
                }
            }
            val t3b = SystemClock.elapsedRealtimeNanos()
            val frame = FrameCodec.encode(
                path = Paths.PONG,
                body = (if (t1 >= 0L) "$PROBE_MAGIC|$t1|$t2|$t3b" else "").toByteArray(),
                seq = sequence.nextSeq(),
                nonce = sequence.nextNonce(),
                hmacKey = keys.hmacKey,
                aeadKey = keys.aeadKey,
            )
            if (writeQueue.trySend(frame).isSuccess) {
                writeSignal.trySend(Unit)
            } else {
                Log.w(TAG, "写队列已关闭，丢弃 pong")
            }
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
            // 按「下一个到期时刻」睡眠，不再固定每 2s 醒一次：
            // 有待回应 ping 睡到超时截止点；空闲睡到该发下一次 ping 的时刻。
            // 收到 PONG 时 [dispatch] 会投递 watchdogWake 提前唤醒，正常心跳周期约每 15s 醒一次。
            val wait = watchdogWaitMs(now(), pingSentAt, lastTxAt)
            withTimeoutOrNull(wait) { watchdogWake.receive() }
            if (state != LinkState.CONNECTED) break

            val t = now()

            // ① 有待回应的 ping：收到了任何数据就说明链路活着，没收到就判死
            if (pingSentAt > 0) {
                if (lastRxAt > pingSentAt) {
                    pingSentAt = 0            // 对端有数据回来（可能 pong，也可能别的），链路正常
                } else if (t - pingSentAt >= HEARTBEAT_TIMEOUT_MS) {
                    setState(
                        LinkState.ERROR,
                        "心跳超时：ping 后 ${(t - pingSentAt) / 1000}s 无响应，判定链路已死"
                    )
                    closeSocketQuietly()
                    break
                }
            }

            // ② 空闲够久且没有待回应的 ping → 主动探活
            if (pingSentAt == 0L && t - lastTxAt >= HEARTBEAT_IDLE_MS) {
                pingSentAt = t
                sendText(Paths.PING, probePingBody())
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
        while (!writeSignal.tryReceive().isFailure) { }
        pipeLock.withLock { frameInFlight = false }
    }

    private fun closeSocketQuietly() {
        // V3：密钥与临时 ECDH 密钥随会话一起销毁，避免下次连接沿用旧密钥
        // （对端已换设备时会全帧校验失败）。
        sessionKeys = null
        finalKeysEstablished = false
        peerEnvelope = null
        pendingLocalHelloJson = null
        ephemeral = null
        handshakeConfirmed = false
        handshakeTimeoutJob?.cancel()
        handshakeTimeoutJob = null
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
