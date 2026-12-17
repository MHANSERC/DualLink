package com.duallink.proto

import java.io.EOFException
import java.io.InputStream
import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 一帧数据（方案 §5.1）。
 *
 * 线上格式 V3（固定头 22 字节 + 变长部分）：
 * ```
 * +--------+------+-------+-------------+--------+-------+--------+------+------+----------+
 * | magic  | ver  | flags | len (4B BE) | pathL  | seq   | nonce  | path | body |   hmac   |
 * | 2B     | 1B   | 1B    |             | 2B BE  | 4B BE | 8B BE  | UTF8 | 见下 | 32B 可选 |
 * +--------+------+-------+-------------+--------+-------+--------+------+------+----------+
 *   0xD1 0x4C  0x03   bit0=加密 bit1=带HMAC
 *   len = pathLen + path 字节数 + body 字段字节数 + （带 AUTH 时的 32 字节 HMAC）
 * ```
 *
 * V3（C 档加固）起 `FLAG_ENCRYPTED` 不再只是空位：置位时 body 字段 = AES-256-GCM 密文 + 16B tag，
 * IV = 帧头 seq(4B BE) || nonce(8B BE)（正好 12 字节），AAD = 帧头 22 字节 || path。
 * 解密在 HMAC 校验之后进行（HMAC 覆盖的是密文，见 [FrameHmac]）。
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
 * 帧编解码器（VERSION 3）。
 *
 * 关键约束（方案 §5.1）：读循环必须处理**半包 / 粘包**。
 * 绝不能假设一次 read() 拿到完整帧 —— 所以这里全部用 readFully 循环读满。
 *
 * 版本互斥（§7.7.3 已定案「方案 A · 硬切」）：读到 `version != 3` 立即抛
 * [ProtocolException]，不做兼容窗口，双端必须同时升级。
 *
 * V3 加密约定（C 档）：
 * - `aeadKey != null` ⇒ 置 `FLAG_ENCRYPTED`，body 经 AES-256-GCM 加密（16 字节 tag 附在密文后）；
 * - 传了 `FLAG_ENCRYPTED` 却没给 `aeadKey` ⇒ 编码侧直接 `require` 拒绝（不允许「假加密」帧）；
 * - 读取侧遇到加密帧但没有 `aeadKey`、或 GCM 认证失败 ⇒ [ProtocolException]。
 */
object FrameCodec {

    const val VERSION: Int = 3
    const val HEADER_SIZE: Int = 22          // 固定头长（V2/V3 相同）
    const val V1_HEADER_SIZE: Int = 10       // 仅用于「先读 10 字节识别版本」
    /**
     * 单帧 payload（path + body 字段）字节上限：16MB（按用户决策保持）。
     *
     * 加密后 body 字段会多出 16 字节 GCM tag，编码侧按「加密后的长度」校验上限，
     * 读取侧按帧头 len 校验（超限按失步断链）。
     */
    const val MAX_LEN: Int = 16 * 1024 * 1024
    const val MIN_LEN: Int = 2
    const val MAX_PATH: Int = 256
    const val HMAC_SIZE: Int = 32

    /** AES-GCM 认证标签长度（字节）。 */
    const val GCM_TAG_SIZE: Int = 16

    /** AES-GCM IV 长度（字节）：seq(4B) + nonce(8B)。 */
    const val GCM_IV_SIZE: Int = 12

    private const val MAGIC_0 = 0xD1
    private const val MAGIC_1 = 0x4C

    /**
     * 编码一帧。
     *
     * 所有新增参数都带默认值，旧调用 `FrameCodec.encode(path, body)` 原样编译通过（明文帧）。
     * - 传 `hmacKey` 即开启帧尾 HMAC（自动置 [Frame.FLAG_AUTH]）；不传则强制清掉该位。
     * - 传 `aeadKey` 即开启 AES-256-GCM 载荷加密（自动置 [Frame.FLAG_ENCRYPTED]）；不传则强制清掉该位。
     */
    fun encode(
        path: String,
        body: ByteArray = ByteArray(0),
        flags: Int = 0,
        seq: Int = 0,
        nonce: Long = 0L,
        hmacKey: ByteArray? = null,
        aeadKey: ByteArray? = null,
    ): ByteArray {
        val pathBytes = path.toByteArray(Charsets.UTF_8)
        require(pathBytes.isNotEmpty()) { "path 不能为空" }
        require(pathBytes.size <= MAX_PATH) { "path 超长：${pathBytes.size} > $MAX_PATH" }

        val auth = hmacKey != null
        val encrypt = aeadKey != null
        if ((flags and Frame.FLAG_ENCRYPTED) != 0 && !encrypt) {
            require(false) { "带加密标志但未提供 aeadKey" }
        }
        if (auth) require(hmacKey!!.size == FrameHmac.KEY_SIZE) { "hmacKey 长度必须 ${FrameHmac.KEY_SIZE} 字节" }
        if (encrypt) require(aeadKey!!.size == HandshakeCrypto.KEY_SIZE) { "aeadKey 长度必须 ${HandshakeCrypto.KEY_SIZE} 字节" }

        val bodyFieldLen = body.size + if (encrypt) GCM_TAG_SIZE else 0
        val payloadLen = pathBytes.size + bodyFieldLen
        require(payloadLen in MIN_LEN..MAX_LEN) { "len 越界：$payloadLen" }

        var effFlags = flags
        effFlags = if (auth) effFlags or Frame.FLAG_AUTH else effFlags and Frame.FLAG_AUTH.inv()
        effFlags = if (encrypt) effFlags or Frame.FLAG_ENCRYPTED else effFlags and Frame.FLAG_ENCRYPTED.inv()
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

        val bodyOffset = HEADER_SIZE + pathBytes.size
        if (encrypt) {
            // AES-GCM：AAD = 帧头 22 字节 || path（认证但不加密，改任一字节 GCM 校验必失败）
            val aad = out.copyOfRange(0, bodyOffset)
            val sealed = encryptAead(aeadKey!!, aeadIv(seq, nonce), aad, body)
            System.arraycopy(sealed, 0, out, bodyOffset, sealed.size)
        } else {
            System.arraycopy(body, 0, out, bodyOffset, body.size)
        }
        if (auth) {
            // HMAC 覆盖帧头 22 字节 + path + body 字段（密文态），不覆盖 HMAC 自身
            val mac = FrameHmac.compute(
                hmacKey!!,
                out.copyOfRange(0, bodyOffset),
                out.copyOfRange(bodyOffset, bodyOffset + bodyFieldLen),
            )
            System.arraycopy(mac, 0, out, HEADER_SIZE + payloadLen, HMAC_SIZE)
        }
        return out
    }

    /**
     * 从流里读一整帧。阻塞直到读满，或流结束（EOFException）。
     *
     * @param hmacKey 带 AUTH 的帧必须给密钥，否则抛 [ProtocolException]；不带 AUTH 的帧可传 null。
     * @param aeadKey 加密帧必须给载荷密钥；明文帧（如 /hello）可传 null。
     * @throws ProtocolException 帧头非法（失步）/ 版本不匹配 / HMAC 校验失败 / 载荷解密认证失败
     */
    fun read(input: InputStream, hmacKey: ByteArray? = null, aeadKey: ByteArray? = null): Frame {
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
            throw ProtocolException("协议版本不匹配：期望 $VERSION，实际 $version（版本互斥硬切，双端需同时升级）")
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
        val encrypted = (flags and Frame.FLAG_ENCRYPTED) != 0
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

        val header = ByteArray(HEADER_SIZE)
        System.arraycopy(head, 0, header, 0, V1_HEADER_SIZE)
        System.arraycopy(ext, 0, header, V1_HEADER_SIZE, ext.size)

        if (auth) {
            if (hmacKey == null) throw ProtocolException("帧带 HMAC 但本端没有密钥")
            val actual = ByteArray(HMAC_SIZE)
            readFully(input, actual, 0, HMAC_SIZE)
            // 重算：帧头 22 字节 + path + body 字段（密文态）
            val expected = FrameHmac.compute(hmacKey, header, rest)
            if (!FrameHmac.matches(expected, actual)) {
                throw ProtocolException("HMAC 校验失败")
            }
        }

        val path = String(rest, 0, pathLen, Charsets.UTF_8)
        val bodyField = if (payloadLen > pathLen) rest.copyOfRange(pathLen, payloadLen) else ByteArray(0)
        val body = if (encrypted) {
            if (aeadKey == null) throw ProtocolException("帧已加密但本端没有载荷密钥")
            require(aeadKey.size == HandshakeCrypto.KEY_SIZE) { "aeadKey 长度必须 ${HandshakeCrypto.KEY_SIZE} 字节" }
            // AAD = 帧头 22 字节 || path；密文 = body 字段（含 16 字节 GCM tag）
            val aad = ByteArray(HEADER_SIZE + pathLen)
            System.arraycopy(header, 0, aad, 0, HEADER_SIZE)
            System.arraycopy(rest, 0, aad, HEADER_SIZE, pathLen)
            try {
                decryptAead(aeadKey, aeadIv(seq, nonce), aad, bodyField)
            } catch (e: GeneralSecurityException) {
                throw ProtocolException("载荷解密认证失败（AES-GCM）：${e.javaClass.simpleName}")
            }
        } else {
            bodyField
        }
        return Frame(path, body, flags, seq, nonce)
    }

    // ---------------------------------------------------------------- AES-GCM

    /** IV = seq(4B BE) || nonce(8B BE)，正好 12 字节；每帧 (seq, nonce) 唯一即 IV 不复用。 */
    private fun aeadIv(seq: Int, nonce: Long): ByteArray {
        val iv = ByteArray(GCM_IV_SIZE)
        writeInt(iv, 0, seq)
        writeLong(iv, 4, nonce)
        return iv
    }

    private fun encryptAead(key: ByteArray, iv: ByteArray, aad: ByteArray, plaintext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_SIZE * 8, iv))
        cipher.updateAAD(aad)
        return cipher.doFinal(plaintext)
    }

    private fun decryptAead(key: ByteArray, iv: ByteArray, aad: ByteArray, ciphertext: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(GCM_TAG_SIZE * 8, iv))
        cipher.updateAAD(aad)
        return cipher.doFinal(ciphertext)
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
