package com.duallink.proto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaPayloadTest {

    @Test
    fun `cmd roundtrip keeps action`() {
        val cmd = MediaCmd(MediaAction.NEXT, ts = 123L)
        val back = MediaCmd.fromJson(cmd.toJson())
        assertEquals(MediaAction.NEXT, back.action)
        assertEquals(123L, back.ts)
    }

    @Test
    fun `action parse is case insensitive`() {
        assertEquals(MediaAction.TOGGLE, MediaAction.parse("toggle"))
        assertEquals(MediaAction.PAUSE, MediaAction.parse("PAUSE"))
    }

    /** 未知动作不能抛异常炸掉链路，返回 null 让上层记日志即可。 */
    @Test
    fun `unknown action parses to null`() {
        assertNull(MediaAction.parse("seek_to_42"))
        assertNull(MediaAction.parse(""))
    }

    @Test
    fun `unknown action in json throws ProtocolException`() {
        var thrown = false
        try {
            MediaCmd.fromJson("""{"action":"rewind","ts":1}""")
        } catch (e: ProtocolException) {
            thrown = true
        }
        assertTrue("应该抛 ProtocolException", thrown)
    }

    @Test
    fun `state roundtrip keeps chinese metadata`() {
        val s = MediaState(
            pkg = "com.tencent.qqmusic",
            app = "QQ音乐",
            title = "晴天",
            artist = "周杰伦",
            album = "叶惠美",
            playing = true,
            pos = 42_000,
            dur = 269_000,
            ts = 1_700_000_000_000,
        )
        val back = MediaState.fromJson(s.toJson())
        assertEquals(s, back)
        assertEquals("晴天", back.title)
    }

    /** 没在放歌时也必须能正常序列化（对端靠这个清空 mini player）。 */
    @Test
    fun `empty state means no session`() {
        val empty = MediaState()
        assertFalse(empty.hasSession)
        val back = MediaState.fromJson(empty.toJson())
        assertEquals(empty, back)
        assertFalse(back.hasSession)
    }

    /** 有会话但没元数据（部分 App 不上报 title）—— hasSession 仍应为 true。 */
    @Test
    fun `session without metadata still counts as session`() {
        val s = MediaState(pkg = "com.x.player", playing = true)
        assertTrue(s.hasSession)
        assertTrue(MediaState.fromJson(s.toJson()).hasSession)
    }

    @Test
    fun `escaped quotes survive roundtrip`() {
        val s = MediaState(pkg = "p", title = """他唱了"晴天"""", artist = "a\\b")
        val back = MediaState.fromJson(s.toJson())
        assertEquals(s.title, back.title)
        assertEquals(s.artist, back.artist)
    }

    // ------------------------------------------------------------ 音量（§5.8 v2）

    @Test
    fun `set volume roundtrip keeps value`() {
        val cmd = MediaCmd(MediaAction.SET_VOLUME, ts = 1L, value = 73)
        val back = MediaCmd.fromJson(cmd.toJson())
        assertEquals(MediaAction.SET_VOLUME, back.action)
        assertEquals(73, back.value)
    }

    /** 旧对端发的报文没有 value 字段：必须解析成 -1（= 无参数），不能变成 0 被当成静音执行。 */
    @Test
    fun `missing value defaults to minus one`() {
        val back = MediaCmd.fromJson("""{"action":"SET_VOLUME","ts":5}""")
        assertEquals(-1, back.value)
    }

    @Test
    fun `state roundtrip keeps volume`() {
        val s = MediaState(pkg = "com.x.player", playing = true, vol = 55)
        assertEquals(55, MediaState.fromJson(s.toJson()).vol)
    }

    /** 老对端不推 vol：默认 -1，UI 据此显示「尚未上报」而不是 0%。 */
    @Test
    fun `missing vol defaults to minus one`() {
        assertEquals(-1, MediaState.fromJson("""{"pkg":"p"}""").vol)
    }
}
