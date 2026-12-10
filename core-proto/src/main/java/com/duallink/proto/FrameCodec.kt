package com.duallink.proto

import java.io.EOFException
import java.io.InputStream

/**
 * 一帧数据（方案 §5.1）。
 *
 * 线上格式（固定头 10 字节 + 变长部分）：
 * ```
 * +--------+------+-------+-------------+--------+------+------+
 * | magic  | ver  | flags | len (4B BE) | pathL  | path | body |
 * | 2B     | 1B   | 1B    |             | 2B BE  | UTF8 | N B  |
 * +--------+------+-------+-------------+--------+------+------+
 *   0xD1 0x4C  0x01   bit0=加密   len = pathL + path 字节数 + body 字节数
 * ```
 */
class Frame(
    val path: String,
    val body: ByteArray = ByteArray(0),
    val flags: Int = 0,
) {
    val isEncrypted: Boolean get() = (flags and FLAG_ENCRYPTED) != 0

    fun bodyText(): String = String(body, Charsets.UTF_8)

    override fun toString(): String = "Frame($path, ${body.size}B, flags=$flags)"

    companion object {
        const val FLAG_ENCRYPTED = 1
    }
}

/** 帧头非法 / 长度越界 —— 按方案 §5.4，这种情况不尝试恢复，直接关会话重连。 */
class ProtocolException(message: String) : Exception(message)

/**
 * 帧编解码器。
 *
 * 关键约束（方案 §5.1）：读循环必须处理**半包 / 粘包**。
 * 绝不能假设一次 read() 拿到完整帧 —— 所以这里全部用 readFully 循环读满。
 */
object FrameCodec {

    const val VERSION: Int = 1
    const val HEADER_SIZE: Int = 10
    const val MAX_LEN: Int = 16 * 1024 * 1024
    const val MIN_LEN: Int = 2
    const val MAX_PATH: Int = 256

    private const val MAGIC_0 = 0xD1
    private const val MAGIC_1 = 0x4C

    fun encode(path: String, body: ByteArray = ByteArray(0), flags: Int = 0): ByteArray {
        val pathBytes = path.toByteArray(Charsets.UTF_8)
        require(pathBytes.isNotEmpty()) { "path 不能为空" }
        require(pathBytes.size <= MAX_PATH) { "path 超长：${pathBytes.size} > $MAX_PATH" }
        val len = pathBytes.size + body.size
        require(len in MIN_LEN..MAX_LEN) { "len 越界：$len" }

        val out = ByteArray(HEADER_SIZE + len)
        out[0] = MAGIC_0.toByte()
        out[1] = MAGIC_1.toByte()
        out[2] = VERSION.toByte()
        out[3] = flags.toByte()
        writeInt(out, 4, len)
        out[8] = ((pathBytes.size ushr 8) and 0xFF).toByte()
        out[9] = (pathBytes.size and 0xFF).toByte()
        System.arraycopy(pathBytes, 0, out, HEADER_SIZE, pathBytes.size)
        System.arraycopy(body, 0, out, HEADER_SIZE + pathBytes.size, body.size)
        return out
    }

    /**
     * 从流里读一整帧。阻塞直到读满，或流结束（EOFException）。
     * @throws ProtocolException 帧头非法（失步）
     */
    fun read(input: InputStream): Frame {
        val header = ByteArray(HEADER_SIZE)
        readFully(input, header, 0, HEADER_SIZE)

        val magic0 = header[0].toInt() and 0xFF
        val magic1 = header[1].toInt() and 0xFF
        if (magic0 != MAGIC_0 || magic1 != MAGIC_1) {
            throw ProtocolException("magic 不匹配：0x%02X 0x%02X".format(magic0, magic1))
        }

        val version = header[2].toInt() and 0xFF
        if (version != VERSION) {
            throw ProtocolException("协议版本不支持：$version")
        }

        val flags = header[3].toInt() and 0xFF
        val len = readInt(header, 4)
        if (len < MIN_LEN || len > MAX_LEN) {
            throw ProtocolException("len 越界（失步）：$len")
        }

        val pathLen = ((header[8].toInt() and 0xFF) shl 8) or (header[9].toInt() and 0xFF)
        if (pathLen < 1 || pathLen > MAX_PATH || pathLen > len) {
            throw ProtocolException("pathL 非法：$pathLen（len=$len）")
        }

        val rest = ByteArray(len)
        readFully(input, rest, 0, len)

        val path = String(rest, 0, pathLen, Charsets.UTF_8)
        val body = if (len > pathLen) rest.copyOfRange(pathLen, len) else ByteArray(0)
        return Frame(path, body, flags)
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
}
