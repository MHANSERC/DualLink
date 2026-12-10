package com.duallink.app.m0

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.UUID

/**
 * M0 预研 · 第 2 项：经典蓝牙 RFCOMM 最小连通自检。
 *
 * 目的只有一个 —— 回答「这两台手机的 RFCOMM 到底能不能跑」。
 * 这是项目命脉（方案 §9 R0）：备用机是 ColorOS 移植包，蓝牙协议栈可能异常。
 *
 * 测试协议（刻意做得极简，不引入 FrameCodec）：
 *   帧 = 4 字节大端长度 + 1024 字节载荷
 *   客户端：发一帧 → 等回显 → 校验内容一致 → 记 RTT，共 10 轮
 *   服务端：收一帧 → 原样回显，共 10 帧
 *
 * 为什么用回显：单向发送无法证明「对端真的收到了完整数据」。
 * 回显 + 内容比对才能证明链路双向可用且无字节损坏。
 */
class RfcommM0(
    private val ctx: Context,
    private val onLog: (String) -> Unit,
) {

    companion object {
        const val TAG = "DualLink-M0"

        /** 固定 UUID，两端必须一致。注意：不是随机值，否则 SDP 对不上。 */
        val UUID_M0: UUID = UUID.fromString("6b1f0c2e-9a4d-4c8b-9f2a-1d3e5a7b9c01")
        const val SERVICE_NAME = "DualLink-M0"

        const val PAYLOAD_SIZE = 1024
        const val ROUNDS = 10
        const val ACCEPT_TIMEOUT_MS = 180_000
        const val MAX_FRAME = 64 * 1024
    }

    private var serverSocket: BluetoothServerSocket? = null
    private var socket: BluetoothSocket? = null
    private var job: Job? = null

    val adapter: BluetoothAdapter? by lazy {
        ctx.getSystemService(BluetoothManager::class.java)?.adapter
    }

    /** 日志同时进 UI 和 logcat —— 我可以从 adb 直接读结果，不用你截图。 */
    private fun log(msg: String) {
        val t = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US).format(java.util.Date())
        Log.i(TAG, msg)
        onLog("[$t] $msg")
    }

    fun bondedDevices(): List<BluetoothDevice> {
        if (!hasBtPermissions(ctx)) return emptyList()
        val a = adapter ?: return emptyList()
        if (!a.isEnabled) return emptyList()
        return try {
            a.bondedDevices.orEmpty().sortedBy { it.safeName() }
        } catch (e: SecurityException) {
            log("读取已配对设备被拒: ${e.message}")
            emptyList()
        }
    }

    // ---------------------------------------------------------------- 服务端

    @SuppressLint("MissingPermission")
    fun startServer(scope: CoroutineScope) {
        val a = adapter ?: run { log("❌ 本机没有蓝牙适配器"); return }
        if (!a.isEnabled) { log("❌ 蓝牙未开启，请先打开蓝牙"); return }
        if (!hasBtPermissions(ctx)) { log("❌ 缺少蓝牙权限"); return }
        if (job?.isActive == true) { log("⚠️ 已有任务在跑，先点「停止」"); return }

        job = scope.launch(Dispatchers.IO) {
            try {
                log("服务端启动，SDP 服务名=$SERVICE_NAME")
                val ss = a.listenUsingRfcommWithServiceRecord(SERVICE_NAME, UUID_M0)
                serverSocket = ss
                log("等待对端连接（超时 ${ACCEPT_TIMEOUT_MS / 1000}s）…")

                val s = ss.accept(ACCEPT_TIMEOUT_MS)
                socket = s
                log("✅ 已接受连接：${s.remoteDevice.safeName()}")
                log("通道=${s.remoteDevice.safeName()} 建立完成，进入回显循环")

                val input = DataInputStream(BufferedInputStream(s.inputStream))
                val output = DataOutputStream(BufferedOutputStream(s.outputStream))

                var ok = 0
                repeat(ROUNDS) { i ->
                    val t0 = System.nanoTime()
                    val frame = readFrame(input)
                    writeFrame(output, frame)
                    ok++
                    val ms = (System.nanoTime() - t0) / 1_000_000.0
                    log("↓ 收到第 ${i + 1}/$ROUNDS 帧 ${frame.size}B → 已回显（${"%.1f".format(ms)}ms）")
                }
                log("🎉 服务端完成 $ok/$ROUNDS 帧回显 —— RFCOMM 双向可用")
            } catch (t: Throwable) {
                log("❌ 服务端异常：${t.javaClass.simpleName}: ${t.message}")
            } finally {
                closeQuietly()
            }
        }
    }

    // ---------------------------------------------------------------- 客户端

    @SuppressLint("MissingPermission")
    fun startClient(device: BluetoothDevice, scope: CoroutineScope) {
        val a = adapter ?: run { log("❌ 本机没有蓝牙适配器"); return }
        if (!a.isEnabled) { log("❌ 蓝牙未开启，请先打开蓝牙"); return }
        if (!hasBtPermissions(ctx)) { log("❌ 缺少蓝牙权限"); return }
        if (job?.isActive == true) { log("⚠️ 已有任务在跑，先点「停止」"); return }

        job = scope.launch(Dispatchers.IO) {
            try {
                log("目标设备：${device.safeName()}")
                log("关闭蓝牙发现（发现过程会严重拖慢连接）")
                try { a.cancelDiscovery() } catch (_: Throwable) {}

                val s = connectWithFallback(device)
                socket = s
                log("✅ 已连接：${s.remoteDevice.safeName()}")

                val input = DataInputStream(BufferedInputStream(s.inputStream))
                val output = DataOutputStream(BufferedOutputStream(s.outputStream))

                var ok = 0
                repeat(ROUNDS) { i ->
                    val payload = makePayload(i)
                    val t0 = System.nanoTime()
                    writeFrame(output, payload)
                    val echo = readFrame(input)
                    val ms = (System.nanoTime() - t0) / 1_000_000.0
                    if (!echo.contentEquals(payload)) {
                        throw IllegalStateException(
                            "第 ${i + 1} 帧内容不一致（发送 ${payload.size}B，收到 ${echo.size}B）"
                        )
                    }
                    ok++
                    log("↑ 第 ${i + 1}/$ROUNDS 帧 ${PAYLOAD_SIZE}B 往返 ${"%.1f".format(ms)}ms 校验通过")
                }
                log("🎉 客户端完成 $ok/$ROUNDS 轮 —— RFCOMM 可用，项目可以继续")
            } catch (t: Throwable) {
                log("❌ 客户端异常：${t.javaClass.simpleName}: ${t.message}")
            } finally {
                closeQuietly()
            }
        }
    }

    /**
     * 先走标准 SDP，失败再退回硬编码通道 1。
     * 移植包最常见的故障就是 SDP 记录缺失 —— 这个回退能把它区分出来：
     * SDP 失败但通道 1 成功 → 协议栈活着，只是 SDP 坏了，可绕。
     * 两个都失败 → 协议栈真坏了，项目暂停。
     */
    @SuppressLint("MissingPermission")
    private fun connectWithFallback(device: BluetoothDevice): BluetoothSocket {
        try {
            log("尝试 SDP 连接 createRfcommSocketToServiceRecord…")
            val s = device.createRfcommSocketToServiceRecord(UUID_M0)
            s.connect()
            log("SDP 连接成功")
            return s
        } catch (e: Throwable) {
            log("SDP 连接失败：${e.javaClass.simpleName}: ${e.message}")
            log("回退：反射 createRfcommSocket(1)（通道 1）…")
            val m = device.javaClass.getMethod(
                "createRfcommSocket",
                Int::class.javaPrimitiveType
            )
            val s = m.invoke(device, 1) as BluetoothSocket
            s.connect()
            log("通道 1 连接成功（说明 SDP 有问题，但 RFCOMM 可用）")
            return s
        }
    }

    // ---------------------------------------------------------------- 帧 IO

    private fun writeFrame(out: DataOutputStream, payload: ByteArray) {
        out.writeInt(payload.size)
        out.write(payload)
        out.flush()
    }

    private fun readFrame(input: DataInputStream): ByteArray {
        val len = input.readInt()
        if (len <= 0 || len > MAX_FRAME) {
            throw IllegalStateException("帧长度非法：$len")
        }
        val buf = ByteArray(len)
        input.readFully(buf)
        return buf
    }

    private fun makePayload(seq: Int): ByteArray {
        val b = ByteArray(PAYLOAD_SIZE)
        for (i in b.indices) {
            b[i] = ((i * 31 + seq * 7) and 0xFF).toByte()
        }
        // 前 4 字节放序号，方便抓包时肉眼确认顺序
        b[0] = (seq ushr 24).toByte()
        b[1] = (seq ushr 16).toByte()
        b[2] = (seq ushr 8).toByte()
        b[3] = seq.toByte()
        return b
    }

    // ---------------------------------------------------------------- 收尾

    fun stop() {
        log("手动停止")
        job?.cancel()
        job = null
        closeQuietly()
    }

    private fun closeQuietly() {
        try { serverSocket?.close() } catch (_: Throwable) {}
        try { socket?.close() } catch (_: Throwable) {}
        serverSocket = null
        socket = null
    }
}

// ---------------------------------------------------------------- 工具

fun hasBtPermissions(ctx: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
    return ContextCompat.checkSelfPermission(ctx, Manifest.permission.BLUETOOTH_CONNECT) ==
        PackageManager.PERMISSION_GRANTED &&
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.BLUETOOTH_SCAN) ==
        PackageManager.PERMISSION_GRANTED
}

fun requiredBtPermissions(): Array<String> =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN)
    } else {
        emptyArray()
    }

@SuppressLint("MissingPermission")
fun BluetoothDevice.safeName(): String = try {
    name ?: address ?: "(未知设备)"
} catch (e: SecurityException) {
    "(无权限读名称)"
}
