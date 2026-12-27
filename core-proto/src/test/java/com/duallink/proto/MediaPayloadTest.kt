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

    // ------------------------------------------------------------ 唤醒对端音乐软件（2026-12-27）

    @Test
    fun `wake list roundtrip keeps multiple apps`() {
        val list = MediaWakeList(
            apps = listOf(
                MediaWakeApp("com.netease.cloudmusic", "网易云音乐"),
                MediaWakeApp("com.tencent.qqmusic", "QQ音乐"),
            ),
            ts = 1_700_000_000_123,
        )
        assertEquals(list, MediaWakeList.fromJson(list.toJson()))
    }

    /** 空列表（= 本机一个都没勾 / 已全部取消）也必须能往返，不能抛异常。 */
    @Test
    fun `empty wake list roundtrips`() {
        val empty = MediaWakeList()
        assertEquals(empty, MediaWakeList.fromJson(empty.toJson()))
    }

    /** 缺字段的老报文 / 空对象：解析成空列表、ts=0，不能崩。 */
    @Test
    fun `missing wake list fields default to empty`() {
        val back = MediaWakeList.fromJson("{}")
        assertTrue(back.apps.isEmpty())
        assertEquals(0L, back.ts)
    }

    /** 展示名里带引号、反斜杠等特殊字符要能原样往返（走 JsonFlat 转义）。 */
    @Test
    fun `wake list label with special chars survives roundtrip`() {
        val list = MediaWakeList(apps = listOf(MediaWakeApp("com.a.b", """A "音乐" \ B""")))
        assertEquals(list, MediaWakeList.fromJson(list.toJson()))
    }

    /** 格式不对的行（没有分隔符 / 包名为空）跳过，其余合法行照常解析。 */
    @Test
    fun `wake list skips malformed lines`() {
        val raw = """{"apps":"com.a.b\u0001A\nno-separator\n\u0001no-pkg\ncom.c.d\u0001C","ts":7}"""
        val back = MediaWakeList.fromJson(raw)
        assertEquals(listOf(MediaWakeApp("com.a.b", "A"), MediaWakeApp("com.c.d", "C")), back.apps)
        assertEquals(7L, back.ts)
    }

    /** 同包名重复时保留第一次出现的那条（顺序即按钮顺序）。 */
    @Test
    fun `wake list dedupes by pkg keeping first`() {
        val raw = """{"apps":"com.a.b\u0001第一次\ncom.a.b\u0001第二次"}"""
        val back = MediaWakeList.fromJson(raw)
        assertEquals(listOf(MediaWakeApp("com.a.b", "第一次")), back.apps)
    }

    /** 超过 MAX_APPS 截断，防异常报文撑爆列表。 */
    @Test
    fun `wake list caps entry count`() {
        val many = (1..40).joinToString("\n") { "com.app$it\u0001App$it" }
        val back = MediaWakeList.fromJson("""{"apps":"$many"}""")
        assertEquals(MediaWakeList.MAX_APPS, back.apps.size)
        assertEquals("com.app1", back.apps.first().pkg)
    }

    /** 展示名首尾空白要去掉；包名同理。 */
    @Test
    fun `wake list trims whitespace`() {
        val back = MediaWakeList.fromJson("""{"apps":"  com.a.b  \u0001  网易云音乐  "}""")
        assertEquals(listOf(MediaWakeApp("com.a.b", "网易云音乐")), back.apps)
    }

    @Test
    fun `wake list rejects nested json`() {
        var thrown = false
        try {
            MediaWakeList.fromJson("""{"apps":{"x":1}}""")
        } catch (e: IllegalArgumentException) {
            thrown = true
        }
        assertTrue("嵌套结构应解析失败", thrown)
    }

    @Test
    fun `launch request roundtrip keeps id pkg ts`() {
        val req = MediaLaunchReq(id = "abc12345", pkg = "com.tencent.qqmusic", ts = 99L)
        assertEquals(req, MediaLaunchReq.fromJson(req.toJson()))
    }

    @Test
    fun `missing launch request fields default to empty`() {
        val back = MediaLaunchReq.fromJson("{}")
        assertEquals("", back.id)
        assertEquals("", back.pkg)
        assertEquals(0L, back.ts)
    }

    @Test
    fun `launch ack roundtrip keeps ok and reason`() {
        val ok = MediaLaunchAck(id = "abc12345", ok = true, reason = "")
        assertEquals(ok, MediaLaunchAck.fromJson(ok.toJson()))
        val fail = MediaLaunchAck(id = "abc12345", ok = false, reason = "本机未安装该应用")
        assertEquals(fail, MediaLaunchAck.fromJson(fail.toJson()))
    }

    /** 缺 ok 字段按失败处理（默认拒绝，不能把坏报文当成成功）。 */
    @Test
    fun `missing ack ok defaults to false`() {
        val back = MediaLaunchAck.fromJson("""{"id":"x","reason":"未安装"}""")
        assertFalse(back.ok)
        assertEquals("未安装", back.reason)
    }
}
