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

    private val key = FrameHmac.deriveKey("device-A", "device-B")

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
    fun `加密标志位可读出`() {
        val bytes = FrameCodec.encode(Paths.NOTIF_POST, "x".toByteArray(), Frame.FLAG_ENCRYPTED)
        val frame = FrameCodec.read(ByteArrayInputStream(bytes))
        assertTrue(frame.isEncrypted)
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
        assertEquals(2, bytes[2].toInt())          // 确认 V2
        bytes[2] = 1                               // 伪造成 V1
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
    fun `派生密钥与设备 ID 顺序无关`() {
        val k1 = FrameHmac.deriveKey("device-A", "device-B")
        val k2 = FrameHmac.deriveKey("device-B", "device-A")
        assertEquals(FrameHmac.KEY_SIZE, k1.size)
        assertArrayEquals(k1, k2)
    }
}
