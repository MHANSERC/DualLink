package com.duallink.proto

import java.io.EOFException
import java.io.InputStream

/**
 * 一帧数据（方案 §5.1）。
 *
 * 线上格式 V2（固定头 22 字节 + 变长部分，见 §7.7.2）：
 * ```
 * +--------+------+-------+-------------+--------+-------+--------+------+------+------+
 * | magic  | ver  | flags | len (4B BE) | pathL  | seq   | nonce  | path | body | hmac |
 * | 2B     | 1B   | 1B    |             | 2B BE  | 4B BE | 8B BE  | UTF8 | N B  | 32B? |
 * +--------+------+-------+-------------+--------+-------+--------+------+------+------+
 *   0xD1 0x4C  0x02   bit0=加密 bit1=带HMAC
 *   len = pathLen + path 字节数 + body 字节数 + （带 AUTH 时的 32 字节 HMAC）
 * ```
 *
 * 末两个字段 `seq` / `nonce` 放在末尾并给默认值，保证既有 `Frame(path, body, flags)` 调用不破。
 */
class Frame(
    val path: String,
    val body: ByteArray = ByteArray(0),
    val flags: Int = 0,
    val seq: Int = 0,
    val nonce: Long = 0L,
) {
    val isEncrypted: Boolean get() = (flags and FLAG_ENCRYPTED) != 0

    val isAuthenticated: Boolean get() = (flags and FLAG_AUTH) != 0

    fun bodyText(): String = String(body, Charsets.UTF_8)

    override fun toString(): String = "Frame($path, ${body.size}B, flags=$flags, seq=$seq)"

    companion object {
        const val FLAG_ENCRYPTED = 1
        const val FLAG_AUTH = 2
    }
}

/** 帧头非法 / 长度越界 —— 按方案 §5.4，这种情况不尝试恢复，直接关会话重连。 */
class ProtocolException(message: String) : Exception(message)

/**
 * 帧编解码器（VERSION 2）。
 *
 * 关键约束（方案 §5.1）：读循环必须处理**半包 / 粘包**。
 * 绝不能假设一次 read() 拿到完整帧 —— 所以这里全部用 readFully 循环读满。
 *
 * V1 / V2 互斥（§7.7.3 已定案「方案 A · 硬切」）：读到 `version != 2` 立即抛
 * [ProtocolException]，不做兼容窗口，双端必须同时升级。
 */
object FrameCodec {

    const val VERSION: Int = 2
    const val HEADER_SIZE: Int = 22          // V2 头长
    const val V1_HEADER_SIZE: Int = 10       // 仅用于「先读 10 字节识别版本」
    /**
     * 单帧 payload（path + body）字节上限：512KB。
     *
     * v1.1 加固 B2：从 16MB 收紧到 512KB。合法业务帧里最大的是剪贴板文本 ——
     * `ClipGuard.MAX_CHARS` 上限 64K 字符，经 `JsonFlat` 编码后：中文约 192KB、
     * 4 字节 emoji 约 256KB、控制字符被转义成 `\uXXXX` 最坏约 384KB；再加路径与字段，
     * 512KB 留有余量。超限在编码侧 `require` 拒绝、读取侧按失步断链，不再为异常帧预分配 16MB。
     */
    const val MAX_LEN: Int = 512 * 1024
    const val MIN_LEN: Int = 2
    const val MAX_PATH: Int = 256
    const val HMAC_SIZE: Int = 32

    private const val MAGIC_0 = 0xD1
    private const val MAGIC_1 = 0x4C

    /**
     * 编码一帧。
     *
     * 所有新增参数都带默认值，旧调用 `FrameCodec.encode(path, body)` 原样编译通过。
     * 传 `hmacKey` 即开启帧尾 HMAC（自动置 [Frame.FLAG_AUTH]）；不传则强制清掉该位。
     */
    fun encode(
        path: String,
        body: ByteArray = ByteArray(0),
        flags: Int = 0,
        seq: Int = 0,
        nonce: Long = 0L,
        hmacKey: ByteArray? = null,
    ): ByteArray {
        val pathBytes = path.toByteArray(Charsets.UTF_8)
        require(pathBytes.isNotEmpty()) { "path 不能为空" }
        require(pathBytes.size <= MAX_PATH) { "path 超长：${pathBytes.size} > $MAX_PATH" }
        val payloadLen = pathBytes.size + body.size
        require(payloadLen in MIN_LEN..MAX_LEN) { "len 越界：$payloadLen" }

        val auth = hmacKey != null
        val effFlags = if (auth) flags or Frame.FLAG_AUTH else flags and Frame.FLAG_AUTH.inv()
        val len = payloadLen + if (auth) HMAC_SIZE else 0

        val out = ByteArray(HEADER_SIZE + len)
        out[0] = MAGIC_0.toByte()
        out[1] = MAGIC_1.toByte()
        out[2] = VERSION.toByte()
        out[3] = effFlags.toByte()
        writeInt(out, 4, len)
        out[8] = ((pathBytes.size ushr 8) and 0xFF).toByte()
        out[9] = (pathBytes.size and 0xFF).toByte()
        writeInt(out, 10, seq)
        writeLong(out, 14, nonce)
        System.arraycopy(pathBytes, 0, out, HEADER_SIZE, pathBytes.size)
        System.arraycopy(body, 0, out, HEADER_SIZE + pathBytes.size, body.size)
        if (auth) {
            // HMAC 覆盖帧头 22 字节 + path + body，不覆盖自身
            val mac = FrameHmac.compute(hmacKey!!, out.copyOfRange(0, HEADER_SIZE + payloadLen))
            System.arraycopy(mac, 0, out, HEADER_SIZE + payloadLen, HMAC_SIZE)
        }
        return out
    }

    /**
     * 从流里读一整帧。阻塞直到读满，或流结束（EOFException）。
     * @param hmacKey 带 AUTH 的帧必须给密钥，否则抛 [ProtocolException]；不带 AUTH 的帧可传 null。
     * @throws ProtocolException 帧头非法（失步）/ 版本不匹配 / HMAC 校验失败
     */
    fun read(input: InputStream, hmacKey: ByteArray? = null): Frame {
        // 1) 先读 V1 头长 10 字节，只为识别 magic 与 version
        val head = ByteArray(V1_HEADER_SIZE)
        readFully(input, head, 0, V1_HEADER_SIZE)

        val magic0 = head[0].toInt() and 0xFF
        val magic1 = head[1].toInt() and 0xFF
        if (magic0 != MAGIC_0 || magic1 != MAGIC_1) {
            throw ProtocolException("magic 不匹配：0x%02X 0x%02X".format(magic0, magic1))
        }

        val version = head[2].toInt() and 0xFF
        if (version != VERSION) {
            throw ProtocolException("协议版本不匹配：期望 $VERSION，实际 $version（V1/V2 互斥，双端需同时升级）")
        }

        val flags = head[3].toInt() and 0xFF
        val len = readInt(head, 4)
        if (len < MIN_LEN || len > MAX_LEN) {
            throw ProtocolException("len 越界（失步）：$len")
        }

        val pathLen = ((head[8].toInt() and 0xFF) shl 8) or (head[9].toInt() and 0xFF)
        if (pathLen < 1 || pathLen > MAX_PATH || pathLen > len) {
            throw ProtocolException("pathL 非法：$pathLen（len=$len）")
        }

        // 2) 再读扩展 12 字节：seq(4B) + nonce(8B)
        val ext = ByteArray(HEADER_SIZE - V1_HEADER_SIZE)
        readFully(input, ext, 0, ext.size)
        val seq = readInt(ext, 0)
        val nonce = readLong(ext, 4)

        val auth = (flags and Frame.FLAG_AUTH) != 0
        val tail = if (auth) HMAC_SIZE else 0
        val payloadLen = len - tail
        if (payloadLen < pathLen) {
            throw ProtocolException("payload 长度不足：$payloadLen < pathLen=$pathLen")
        }
        if (payloadLen < MIN_LEN) {
            throw ProtocolException("len 越界（失步）：$payloadLen")
        }

        val rest = ByteArray(payloadLen)
        readFully(input, rest, 0, payloadLen)

        if (auth) {
            if (hmacKey == null) throw ProtocolException("帧带 HMAC 但本端没有密钥")
            val actual = ByteArray(HMAC_SIZE)
            readFully(input, actual, 0, HMAC_SIZE)
            // 重算：帧头 22 字节 + path + body
            val head22 = ByteArray(HEADER_SIZE)
            System.arraycopy(head, 0, head22, 0, V1_HEADER_SIZE)
            System.arraycopy(ext, 0, head22, V1_HEADER_SIZE, ext.size)
            val expected = FrameHmac.compute(hmacKey, head22, rest)
            if (!FrameHmac.matches(expected, actual)) {
                throw ProtocolException("HMAC 校验失败")
            }
        }

        val path = String(rest, 0, pathLen, Charsets.UTF_8)
        val body = if (payloadLen > pathLen) rest.copyOfRange(pathLen, payloadLen) else ByteArray(0)
        return Frame(path, body, flags, seq, nonce)
    }

    // ---------------------------------------------------------------- 内部

    private fun readFully(input: InputStream, buf: ByteArray, off: Int, len: Int) {
        var read = 0
        while (read < len) {
            val n = input.read(buf, off + read, len - read)
            if (n < 0) throw EOFException("流已结束，期望 $len 字节，实际 $read")
            read += n
        }
    }

    private fun writeInt(buf: ByteArray, off: Int, v: Int) {
        buf[off] = (v ushr 24).toByte()
        buf[off + 1] = (v ushr 16).toByte()
        buf[off + 2] = (v ushr 8).toByte()
        buf[off + 3] = v.toByte()
    }

    private fun readInt(buf: ByteArray, off: Int): Int =
        ((buf[off].toInt() and 0xFF) shl 24) or
            ((buf[off + 1].toInt() and 0xFF) shl 16) or
            ((buf[off + 2].toInt() and 0xFF) shl 8) or
            (buf[off + 3].toInt() and 0xFF)

    private fun writeLong(buf: ByteArray, off: Int, v: Long) {
        buf[off] = (v ushr 56).toByte()
        buf[off + 1] = (v ushr 48).toByte()
        buf[off + 2] = (v ushr 40).toByte()
        buf[off + 3] = (v ushr 32).toByte()
        buf[off + 4] = (v ushr 24).toByte()
        buf[off + 5] = (v ushr 16).toByte()
        buf[off + 6] = (v ushr 8).toByte()
        buf[off + 7] = v.toByte()
    }

    private fun readLong(buf: ByteArray, off: Int): Long =
        ((buf[off].toLong() and 0xFF) shl 56) or
            ((buf[off + 1].toLong() and 0xFF) shl 48) or
            ((buf[off + 2].toLong() and 0xFF) shl 40) or
            ((buf[off + 3].toLong() and 0xFF) shl 32) or
            ((buf[off + 4].toLong() and 0xFF) shl 24) or
            ((buf[off + 5].toLong() and 0xFF) shl 16) or
            ((buf[off + 6].toLong() and 0xFF) shl 8) or
            (buf[off + 7].toLong() and 0xFF)
}
