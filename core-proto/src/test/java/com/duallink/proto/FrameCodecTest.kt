package com.duallink.proto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream

/**
 * 帧协议的边界情况全靠单测覆盖 —— 这些 bug 在真机上极难复现，
 * 所以 :core-proto 必须零 Android 依赖，能在 JVM 上直接跑。
 *
 * V2 改造后本文件分两段：前 8 例是 V1 时代就有的基础用例（按 V2 帧头修正），
 * 后 6 例是 §7.7.2 新增的 seq / nonce / HMAC / 版本互斥用例。
 * V3（C 档）起追加 AES-256-GCM 载荷加密用例（尾段）。
 */
class FrameCodecTest {

    /** 每次只吐 1 字节，模拟最恶劣的半包情况（TCP/RFCOMM 都可能这样）。 */
    private class TrickleStream(private val data: ByteArray) : InputStream() {
        private var i = 0
        override fun read(): Int = if (i < data.size) data[i++].toInt() and 0xFF else -1
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (i >= data.size) return -1
            b[off] = data[i++]
            return 1
        }
    }

    private val nonceA = "0123456789abcdef0123456789abcdef"
    private val nonceB = "fedcba9876543210fedcba9876543210"
    private val key = FrameHmac.deriveSessionKey("device-A", nonceA, "device-B", nonceB)

    // ------------------------------------------------------------ 基础 8 例

    @Test
    fun `编码后解码得到同一帧`() {
        val body = "{\"title\":\"张三\"}".toByteArray()
        val bytes = FrameCodec.encode(Paths.NOTIF_POST, body)
        val frame = FrameCodec.read(ByteArrayInputStream(bytes))

        assertEquals(Paths.NOTIF_POST, frame.path)
        assertEquals(String(body), frame.bodyText())
        assertEquals(0, frame.flags)
        assertFalse(frame.isAuthenticated)
    }

    @Test
    fun `半包 —— 每次只读 1 字节也能读完整帧`() {
        val body = ByteArray(1024) { (it % 251).toByte() }
        val bytes = FrameCodec.encode(Paths.NOTIF_POST, body)
        val frame = FrameCodec.read(TrickleStream(bytes))

        assertEquals(Paths.NOTIF_POST, frame.path)
        assertTrue(body.contentEquals(frame.body))
    }

    @Test
    fun `粘包 —— 一个流里连续两帧能依次读出`() {
        val a = FrameCodec.encode(Paths.PING, "1".toByteArray())
        val b = FrameCodec.encode(Paths.PONG, "2".toByteArray())
        val stream = ByteArrayInputStream(a + b)

        val f1 = FrameCodec.read(stream)
        val f2 = FrameCodec.read(stream)

        assertEquals(Paths.PING, f1.path)
        assertEquals("1", f1.bodyText())
        assertEquals(Paths.PONG, f2.path)
        assertEquals("2", f2.bodyText())
    }

    @Test
    fun `空 body 也合法`() {
        val bytes = FrameCodec.encode(Paths.PING)
        val frame = FrameCodec.read(ByteArrayInputStream(bytes))
        assertEquals(Paths.PING, frame.path)
        assertEquals(0, frame.body.size)
    }

    @Test
    fun `magic 错误判定为失步`() {
        val bytes = FrameCodec.encode(Paths.PING)
        bytes[0] = 0x00
        try {
            FrameCodec.read(ByteArrayInputStream(bytes))
            fail("应该抛 ProtocolException")
        } catch (e: ProtocolException) {
            assertTrue(e.message!!.contains("magic"))
        }
    }

    @Test
    fun `len 越界判定为失步`() {
        val bytes = FrameCodec.encode(Paths.PING)
        // 把 len 改成 0
        bytes[4] = 0; bytes[5] = 0; bytes[6] = 0; bytes[7] = 0
        try {
            FrameCodec.read(ByteArrayInputStream(bytes))
            fail("应该抛 ProtocolException")
        } catch (e: ProtocolException) {
            assertTrue(e.message!!.contains("len"))
        }
    }

    @Test
    fun `带加密标志但未提供 aeadKey 编码被拒`() {
        try {
            FrameCodec.encode(Paths.NOTIF_POST, "x".toByteArray(), Frame.FLAG_ENCRYPTED)
            fail("假加密帧应被拒绝")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("aeadKey"))
        }
    }

    @Test
    fun `中文路径与中文正文不乱码`() {
        val bytes = FrameCodec.encode("/测试/路径", "中文内容".toByteArray())
        val frame = FrameCodec.read(ByteArrayInputStream(bytes))
        assertEquals("/测试/路径", frame.path)
        assertEquals("中文内容", frame.bodyText())
    }

    // ------------------------------------------------- V2 新增 6 例（§7.7.2）

    @Test
    fun `V1 帧头被拒绝 —— 版本互斥硬切`() {
        val bytes = FrameCodec.encode(Paths.PING)
        assertEquals(3, bytes[2].toInt())          // 确认 V3
        bytes[2] = 2                               // 伪造成 V2（旧版）
        try {
            FrameCodec.read(ByteArrayInputStream(bytes))
            fail("V1 版本应被拒绝")
        } catch (e: ProtocolException) {
            assertTrue(e.message!!.contains("版本"))
        }
    }

    @Test
    fun `seq 与 nonce 往返一致`() {
        val seq = 0x01020304
        val nonce = 0x1122334455667788L
        val bytes = FrameCodec.encode(Paths.PING, "p".toByteArray(), 0, seq, nonce)
        val frame = FrameCodec.read(ByteArrayInputStream(bytes))

        assertEquals(seq, frame.seq)
        assertEquals(nonce, frame.nonce)
        assertEquals(Paths.PING, frame.path)
    }

    @Test
    fun `带 HMAC 的帧能正常编解码`() {
        val body = "{\"k\":\"v\"}".toByteArray()
        val bytes = FrameCodec.encode(Paths.NOTIF_POST, body, 0, 7, 99L, key)
        val frame = FrameCodec.read(ByteArrayInputStream(bytes), key)

        assertEquals(Paths.NOTIF_POST, frame.path)
        assertEquals(String(body), frame.bodyText())
        assertEquals(7, frame.seq)
        assertEquals(99L, frame.nonce)
        assertTrue(frame.isAuthenticated)
        // len 必须把 32 字节 HMAC 算进去
        assertEquals(FrameCodec.HEADER_SIZE + frame.path.toByteArray().size + body.size + 32, bytes.size)
    }

    @Test
    fun `body 被篡改 HMAC 校验失败`() {
        val bytes = FrameCodec.encode(Paths.NOTIF_POST, "abcd".toByteArray(), 0, 1, 2L, key)
        val bodyStart = FrameCodec.HEADER_SIZE + Paths.NOTIF_POST.toByteArray().size
        bytes[bodyStart] = (bytes[bodyStart] + 1).toByte()
        try {
            FrameCodec.read(ByteArrayInputStream(bytes), key)
            fail("body 篡改应校验失败")
        } catch (e: ProtocolException) {
            assertTrue(e.message!!.contains("HMAC"))
        }
    }

    @Test
    fun `帧头 seq 被篡改 HMAC 校验失败`() {
        val bytes = FrameCodec.encode(Paths.NOTIF_POST, "abcd".toByteArray(), 0, 1, 2L, key)
        bytes[10] = (bytes[10].toInt() xor 0xFF).toByte()   // seq 首字节
        try {
            FrameCodec.read(ByteArrayInputStream(bytes), key)
            fail("seq 篡改应校验失败")
        } catch (e: ProtocolException) {
            assertTrue(e.message!!.contains("HMAC"))
        }
    }

    @Test
    fun `带 HMAC 的帧缺少密钥时报错`() {
        val bytes = FrameCodec.encode(Paths.PING, "x".toByteArray(), 0, 1, 2L, key)
        try {
            FrameCodec.read(ByteArrayInputStream(bytes))
            fail("缺密钥应报错")
        } catch (e: ProtocolException) {
            assertTrue(e.message!!.contains("密钥"))
        }
    }

    @Test
    fun `派生会话密钥与设备 ID 顺序无关`() {
        val n1 = "0123456789abcdef0123456789abcdef"
        val n2 = "fedcba9876543210fedcba9876543210"
        val k1 = FrameHmac.deriveSessionKey("device-A", n1, "device-B", n2)
        val k2 = FrameHmac.deriveSessionKey("device-B", n2, "device-A", n1)
        assertEquals(FrameHmac.KEY_SIZE, k1.size)
        assertArrayEquals(k1, k2)
    }

    // ------------------------------------------------- 单帧上限边界（B2 收紧后已按用户决策恢复 16MB，边界用例保留）

    @Test
    fun `恰好 MAX_LEN 的帧可编码解码`() {
        val pathBytes = Paths.PING.toByteArray(Charsets.UTF_8)
        val body = ByteArray(FrameCodec.MAX_LEN - pathBytes.size) { 0x61 }
        val bytes = FrameCodec.encode(Paths.PING, body)
        val frame = FrameCodec.read(ByteArrayInputStream(bytes))
        assertEquals(FrameCodec.MAX_LEN, pathBytes.size + frame.body.size)
        assertEquals(body.size, frame.body.size)
    }

    @Test
    fun `超过 MAX_LEN 一字节编码被拒`() {
        val pathBytes = Paths.PING.toByteArray(Charsets.UTF_8)
        val body = ByteArray(FrameCodec.MAX_LEN - pathBytes.size + 1)
        try {
            FrameCodec.encode(Paths.PING, body)
            fail("超上限应抛 IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("len"))
        }
    }

    @Test
    fun `读取时 len 超过上限判定为失步`() {
        val bytes = FrameCodec.encode(Paths.PING)
        val over = FrameCodec.MAX_LEN + 1
        bytes[4] = ((over ushr 24) and 0xFF).toByte()
        bytes[5] = ((over ushr 16) and 0xFF).toByte()
        bytes[6] = ((over ushr 8) and 0xFF).toByte()
        bytes[7] = (over and 0xFF).toByte()
        try {
            FrameCodec.read(ByteArrayInputStream(bytes))
            fail("len 超上限应抛 ProtocolException")
        } catch (e: ProtocolException) {
            assertTrue(e.message!!.contains("len"))
        }
    }

    @Test
    fun `单帧上限保持 16MB 且合法剪贴板最坏帧不超上限`() {
        assertEquals(16 * 1024 * 1024, FrameCodec.MAX_LEN)
        // ClipGuard.MAX_CHARS = 64K 字符：4 字节 emoji 与 控制字符（经 JsonFlat 转义成 \uXXXX）
        val emoji = JsonFlat.encode(mapOf("text" to "😀".repeat(64 * 1024)))
        val escaped = JsonFlat.encode(mapOf("text" to "\u0001".repeat(64 * 1024)))
        assertTrue(emoji.toByteArray(Charsets.UTF_8).size < FrameCodec.MAX_LEN)
        assertTrue(escaped.toByteArray(Charsets.UTF_8).size < FrameCodec.MAX_LEN)
        // 最坏形态也能真实编解码
        val path = Paths.CLIP_TEXT
        val payload = escaped.toByteArray(Charsets.UTF_8)
        val bytes = FrameCodec.encode(path, payload)
        assertEquals(payload.size, FrameCodec.read(ByteArrayInputStream(bytes)).body.size)
    }

    // ------------------------------------------------- V3 加密（C 档：AES-256-GCM）

    private val aeadKey = ByteArray(32) { (it + 0x21).toByte() }
    private val wrongAeadKey = ByteArray(32) { (it + 0x71).toByte() }

    @Test
    fun `加密并带 HMAC 的帧往返一致且长度含 tag 与 HMAC`() {
        val body = "{\"title\":\"秘密内容\"}".toByteArray()
        val bytes = FrameCodec.encode(Paths.NOTIF_POST, body, 0, 7, 99L, key, aeadKey)
        val frame = FrameCodec.read(ByteArrayInputStream(bytes), key, aeadKey)

        assertEquals(Paths.NOTIF_POST, frame.path)
        assertEquals(String(body), frame.bodyText())
        assertEquals(7, frame.seq)
        assertEquals(99L, frame.nonce)
        assertTrue(frame.isEncrypted)
        assertTrue(frame.isAuthenticated)
        // len 必须把 path + 密文 + 16B GCM tag + 32B HMAC 都算进去
        assertEquals(
            FrameCodec.HEADER_SIZE + Paths.NOTIF_POST.toByteArray().size + body.size +
                FrameCodec.GCM_TAG_SIZE + FrameCodec.HMAC_SIZE,
            bytes.size,
        )
        assertEquals(body.size + FrameCodec.GCM_TAG_SIZE + FrameCodec.HMAC_SIZE, bytes.size - FrameCodec.HEADER_SIZE - Paths.NOTIF_POST.toByteArray().size)
    }

    @Test
    fun `加密帧线上字节不包含明文`() {
        val secret = "我的银行卡密码是-807193".toByteArray(Charsets.UTF_8)
        val bytes = FrameCodec.encode(Paths.NOTIF_POST, secret, 0, 1, 7L, key, aeadKey)
        assertFalse(indexOfSubarray(bytes, secret) >= 0)
        // 路径明文仍可见（只有 body 加密），但正文不可见
        assertTrue(indexOfSubarray(bytes, Paths.NOTIF_POST.toByteArray()) >= 0)
    }

    @Test
    fun `加密帧空 body 也可往返`() {
        val bytes = FrameCodec.encode(Paths.PING, ByteArray(0), 0, 1, 2L, key, aeadKey)
        val frame = FrameCodec.read(ByteArrayInputStream(bytes), key, aeadKey)
        assertEquals(0, frame.body.size)
        assertTrue(frame.isEncrypted)
        assertEquals(FrameCodec.GCM_TAG_SIZE, bytes.size - FrameCodec.HEADER_SIZE - Paths.PING.toByteArray().size - FrameCodec.HMAC_SIZE)
    }

    @Test
    fun `加密帧缺少载荷密钥读取报错`() {
        val bytes = FrameCodec.encode(Paths.NOTIF_POST, "x".toByteArray(), 0, 1, 2L, key, aeadKey)
        try {
            FrameCodec.read(ByteArrayInputStream(bytes), key)
            fail("缺 aeadKey 应抛 ProtocolException")
        } catch (e: ProtocolException) {
            assertTrue(e.message!!.contains("载荷密钥"))
        }
    }

    @Test
    fun `错误载荷密钥解密认证失败`() {
        val bytes = FrameCodec.encode(Paths.NOTIF_POST, "x".toByteArray(), 0, 1, 2L, key, aeadKey)
        try {
            FrameCodec.read(ByteArrayInputStream(bytes), key, wrongAeadKey)
            fail("错误 aeadKey 应失败")
        } catch (e: ProtocolException) {
            assertTrue(e.message!!.contains("GCM"))
        }
    }

    @Test
    fun `密文篡改一字节 GCM 认证失败`() {
        val bytes = FrameCodec.encode(Paths.NOTIF_POST, "abcd".toByteArray(), 0, 1, 2L, null, aeadKey)
        bytes[bytes.size - 1] = (bytes[bytes.size - 1].toInt() xor 0x01).toByte()
        try {
            FrameCodec.read(ByteArrayInputStream(bytes), null, aeadKey)
            fail("密文篡改应失败")
        } catch (e: ProtocolException) {
            assertTrue(e.message!!.contains("GCM"))
        }
    }

    @Test
    fun `加密帧带 HMAC 时密文篡改先被 HMAC 拦下`() {
        val bytes = FrameCodec.encode(Paths.NOTIF_POST, "abcd".toByteArray(), 0, 1, 2L, key, aeadKey)
        val bodyStart = FrameCodec.HEADER_SIZE + Paths.NOTIF_POST.toByteArray().size
        bytes[bodyStart] = (bytes[bodyStart].toInt() xor 0xFF).toByte()
        try {
            FrameCodec.read(ByteArrayInputStream(bytes), key, aeadKey)
            fail("HMAC 应校验失败")
        } catch (e: ProtocolException) {
            assertTrue(e.message!!.contains("HMAC"))
        }
    }

    @Test
    fun `帧头 seq 被改导致 IV 与 AAD 变化解密失败`() {
        val bytes = FrameCodec.encode(Paths.NOTIF_POST, "abcd".toByteArray(), 0, 5, 2L, null, aeadKey)
        bytes[10] = (bytes[10].toInt() xor 0x01).toByte()
        try {
            FrameCodec.read(ByteArrayInputStream(bytes), null, aeadKey)
            fail("seq 篡改应解密失败")
        } catch (e: ProtocolException) {
            assertTrue(e.message!!.contains("GCM"))
        }
    }

    @Test
    fun `加密帧以半包方式仍能完整读出`() {
        val body = ByteArray(1024) { (it % 251).toByte() }
        val bytes = FrameCodec.encode(Paths.NOTIF_POST, body, 0, 3, 4L, key, aeadKey)
        val frame = FrameCodec.read(TrickleStream(bytes), key, aeadKey)
        assertEquals(Paths.NOTIF_POST, frame.path)
        assertTrue(body.contentEquals(frame.body))
    }

    @Test
    fun `aeadKey 长度必须是 32 字节`() {
        try {
            FrameCodec.encode(Paths.PING, aeadKey = ByteArray(16))
            fail("错误长度应被拒")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("aeadKey"))
        }
    }

    @Test
    fun `同一明文不同 seq 或 nonce 密文不同`() {
        val a = FrameCodec.encode(Paths.NOTIF_POST, "same".toByteArray(), 0, 1, 10L, key, aeadKey)
        val b = FrameCodec.encode(Paths.NOTIF_POST, "same".toByteArray(), 0, 2, 10L, key, aeadKey)
        val c = FrameCodec.encode(Paths.NOTIF_POST, "same".toByteArray(), 0, 1, 11L, key, aeadKey)
        val bodyOff = FrameCodec.HEADER_SIZE + Paths.NOTIF_POST.toByteArray().size
        assertFalse(a.copyOfRange(bodyOff, bodyOff + 5).contentEquals(b.copyOfRange(bodyOff, bodyOff + 5)))
        assertFalse(a.copyOfRange(bodyOff, bodyOff + 5).contentEquals(c.copyOfRange(bodyOff, bodyOff + 5)))
    }

    private fun indexOfSubarray(haystack: ByteArray, needle: ByteArray): Int {
        if (needle.isEmpty() || needle.size > haystack.size) return -1
        outer@ for (i in 0..haystack.size - needle.size) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }
}
