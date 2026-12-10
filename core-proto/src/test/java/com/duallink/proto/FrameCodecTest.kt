package com.duallink.proto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream

/**
 * 帧协议的边界情况全靠单测覆盖 —— 这些 bug 在真机上极难复现，
 * 所以 :core-proto 必须零 Android 依赖，能在 JVM 上直接跑。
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

    @Test
    fun `编码后解码得到同一帧`() {
        val body = "{\"title\":\"张三\"}".toByteArray()
        val bytes = FrameCodec.encode(Paths.NOTIF_POST, body)
        val frame = FrameCodec.read(ByteArrayInputStream(bytes))

        assertEquals(Paths.NOTIF_POST, frame.path)
        assertEquals(String(body), frame.bodyText())
        assertEquals(0, frame.flags)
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
}
