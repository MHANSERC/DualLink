package com.duallink.proto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class JsonFlatTest {

    @Test
    fun `扁平对象往返`() {
        val src = linkedMapOf<String, Any?>(
            "id" to "0|com.tencent.mm|1234|1699999999",
            "pkg" to "com.tencent.mm",
            "app" to "微信",
            "title" to "张三",
            "text" to "在吗",
            "ts" to 1699999999000L,
            "dismissible" to true,
        )
        val back = JsonFlat.decode(JsonFlat.encode(src))

        assertEquals("0|com.tencent.mm|1234|1699999999", back["id"])
        assertEquals("微信", back["app"])
        assertEquals(1699999999000L, back["ts"])
        assertEquals(true, back["dismissible"])
    }

    @Test
    fun `转义字符正确往返`() {
        val tricky = "引号\"反斜杠\\换行\n制表\t回车\r"
        val json = JsonFlat.encode(mapOf("v" to tricky))
        assertEquals(tricky, JsonFlat.decode(json)["v"])
    }

    @Test
    fun `嵌套结构显式报错而不是静默出错`() {
        try {
            JsonFlat.decode("""{"a":{"b":1}}""")
            fail("应该抛异常")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("嵌套"))
        }
    }

    @Test
    fun `空对象可解析`() {
        assertTrue(JsonFlat.decode("{}").isEmpty())
    }

    @Test
    fun `通知载荷往返`() {
        val p = NotifPayload(
            id = "1|com.tencent.mm|42|1699999999",
            pkg = "com.tencent.mm",
            app = "微信",
            title = "张三",
            text = "在吗",
            big = "在吗\n在吗",
            cat = "msg",
            ts = 1699999999000L,
            dismissible = true,
        )
        val back = NotifPayload.fromJson(p.toJson())
        assertEquals(p, back)
    }

    @Test
    fun `同一通知被更新时去重键必须不同`() {
        val first = NotifPayload(id = "0|com.tencent.mobileqq|100|tag", pkg = "com.tencent.mobileqq", app = "QQ", title = "17MAX", text = "test1", ts = 1000L)
        val updated = first.copy(text = "17MAX(2条新消息)", ts = 2000L)

        // id 相同（QQ 复用同一个通知槽位），但内容更新了 —— 不能被当成重复帧丢掉
        assertEquals(first.id, updated.id)
        assertTrue("更新后的去重键必须不同", first.dedupKey() != updated.dedupKey())
    }

    @Test
    fun `补发同一帧时去重键必须相同`() {
        val p = NotifPayload(id = "0|com.tencent.mm|1", pkg = "com.tencent.mm", app = "微信", title = "a", text = "b", ts = 500L)
        assertEquals(p.dedupKey(), p.copy().dedupKey())
    }

    @Test
    fun `消除帧往返后 id 不变 —— 对端靠它定位要 cancel 的通知`() {
        // /notif/remove 复用通知体序列化（方案 §5.3）。接收端用 TAG_PREFIX + id 生成 tag、
        // 用 id 的哈希生成通知 id，所以 remove 帧的 id 必须与 post 帧完全一致。
        val p = NotifPayload(
            id = "0|com.tencent.mm|1234|1699999999",
            pkg = "com.tencent.mm",
            app = "微信",
            title = "张三",
            text = "",
            ts = 1699999999000L,
        )
        val back = NotifPayload.fromJson(p.toJson())
        assertEquals(p.id, back.id)
        assertEquals(p.ts, back.ts)
        // text/big/cat 走默认值 —— 消除帧没有正文也不能解析失败
        assertEquals("", back.text)
        assertEquals("", back.big)
        assertEquals("", back.cat)
        assertEquals(p.dedupKey(), back.dedupKey())
    }

    @Test
    fun `会话头像字段往返后原样保留`() {
        val b64 = "iVBORw0KGgoAAAANSUhEUgAAAGAAAABgCAYAAADimHc4+/=="
        val icon = "iVBORw0KGgoAAAANSUhEUgAAAGAAAABgCAYAAADimHc4AQ=="
        val p = NotifPayload(
            id = "0|com.tencent.mobileqq|515", pkg = "com.tencent.mobileqq", app = "QQ",
            title = "群友", text = "你好", ts = 100L, avatar = b64, appIcon = icon,
        )
        val back = NotifPayload.fromJson(p.toJson())
        assertEquals(b64, back.avatar)
        assertEquals(icon, back.appIcon)
        assertEquals(p, back)
    }

    @Test
    fun `旧版对端不带头像字段时默认空串`() {
        val oldJson = """{"id":"0|com.tencent.mm|1","pkg":"com.tencent.mm","app":"微信","title":"张三","text":"在吗","big":"","cat":"","ts":500,"dismissible":true}"""
        val p = NotifPayload.fromJson(oldJson)
        assertEquals("", p.avatar)
        assertEquals("", p.appIcon)
        assertEquals("张三", p.title)
        assertEquals(500L, p.ts)
    }
}
