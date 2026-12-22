package com.duallink.app.notif

import com.duallink.proto.NotifPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 镜像会话历史纯逻辑边界用例（2026-12-22 修复「历史消息串进错误对话」）。
 *
 * 覆盖：
 * 1. 标题归一化（未读角标剥离、普通括号不误伤、多次连续剥离）；
 * 2. 会话键（同 id 换标题分桶 / 同会话角标变化仍同桶 / 同名不同 id 不合并 / 空标题兜底）；
 * 3. 正文拆行（多行 + 单行、纯数字丢弃、帧内去重、空内容退回标题）；
 * 4. 历史合并（整段快照不重复、单条重复只刷新时间、倒序快照、乱序补发重排、条数上限）。
 */
class NotifHistoryTest {

    private fun payload(
        id: String = "0|com.tencent.mobileqq|100|null|10234",
        pkg: String = "com.tencent.mobileqq",
        title: String = "17MAX",
        text: String = "你好",
        big: String = "",
        ts: Long = 1000L,
    ) = NotifPayload(
        id = id,
        pkg = pkg,
        app = "QQ",
        title = title,
        text = text,
        big = big,
        ts = ts,
    )

    // ------------------------------------------------------------ 标题归一化

    @Test
    fun 去掉半角与全角未读角标() {
        assertEquals("17MAX", NotifHistory.normalizeTitle("17MAX(7条新消息)"))
        assertEquals("17MAX", NotifHistory.normalizeTitle("17MAX（2条未读）"))
        assertEquals("群聊", NotifHistory.normalizeTitle("群聊 [3条]"))
        assertEquals("群聊", NotifHistory.normalizeTitle("群聊 (1条消息)"))
    }

    @Test
    fun 普通括号与数字标题不被误伤() {
        assertEquals("17MAX", NotifHistory.normalizeTitle("17MAX"))
        assertEquals("项目群(2024)", NotifHistory.normalizeTitle("项目群(2024)"))
        assertEquals("10086", NotifHistory.normalizeTitle("10086"))
        assertEquals("", NotifHistory.normalizeTitle("  "))
    }

    @Test
    fun 连续多个未读角标全部剥离() {
        assertEquals("17MAX", NotifHistory.normalizeTitle("17MAX(2条新消息)(3条新消息)"))
    }

    // ------------------------------------------------------------ 会话键

    @Test
    fun 同一个通知id换成另一个联系人必须分到不同会话() {
        val a = NotifHistory.sessionKey(payload(title = "17MAX"))
        val b = NotifHistory.sessionKey(payload(title = "张三"))
        assertNotEquals(a, b)
        assertTrue(a.contains("17MAX"))
        assertTrue(b.contains("张三"))
    }

    @Test
    fun 同一会话的未读角标变化仍落在同一会话() {
        val a = NotifHistory.sessionKey(payload(title = "17MAX(2条新消息)"))
        val b = NotifHistory.sessionKey(payload(title = "17MAX(7条新消息)"))
        assertEquals(a, b)
        val c = NotifHistory.sessionKey(payload(title = "17MAX"))
        assertEquals(a, c)
    }

    @Test
    fun 同名不同通知id不能并进同一个会话() {
        val a = NotifHistory.sessionKey(payload(id = "0|com.tencent.mobileqq|100|null|10234", title = "张三"))
        val b = NotifHistory.sessionKey(payload(id = "0|com.tencent.mobileqq|101|null|10234", title = "张三"))
        assertNotEquals(a, b)
    }

    @Test
    fun 不同应用相同标题不合并_空标题退回包名与id() {
        val qq = NotifHistory.sessionKey(payload(pkg = "com.tencent.mobileqq", title = "张三"))
        val wx = NotifHistory.sessionKey(payload(pkg = "com.tencent.mm", title = "张三"))
        assertNotEquals(qq, wx)
        val empty = NotifHistory.sessionKey(payload(title = "  "))
        assertEquals("com.tencent.mobileqq|0|com.tencent.mobileqq|100|null|10234", empty)
    }

    // ------------------------------------------------------------ 拆行

    @Test
    fun 多行正文与单行正文合并拆出_纯数字丢弃_帧内去重() {
        val lines = NotifHistory.linesOf(
            payload(title = "17MAX(2条新消息)", text = "7", big = "张三: 在吗\n\n李四: 好的\n张三: 在吗\n5")
        )
        assertEquals(listOf("张三: 在吗", "李四: 好的"), lines)
    }

    @Test
    fun 一行都不剩时退回原始标题() {
        val lines = NotifHistory.linesOf(payload(title = "17MAX(7条新消息)", text = "7", big = ""))
        assertEquals(listOf("17MAX(7条新消息)"), lines)
    }

    // ------------------------------------------------------------ 合并

    @Test
    fun 空历史按到达顺序写入并带同帧下标时间() {
        val out = NotifHistory.merge(emptyList(), listOf("a", "b", "c"), 1000L)
        assertEquals(listOf("a", "b", "c"), out.map { it.text })
        assertEquals(listOf(1000L, 1001L, 1002L), out.map { it.ts })
    }

    @Test
    fun 整段快照递进只追加新增行_旧行不重复() {
        // 第一帧：2 条；第二帧：同会话 InboxStyle 快照扩成 3 条
        val first = NotifHistory.merge(emptyList(), listOf("m1", "m2"), 100L)
        val second = NotifHistory.merge(first, listOf("m1", "m2", "m3"), 200L)
        assertEquals(listOf("m1", "m2", "m3"), second.map { it.text })
        // 重叠部分刷新 ts，新行按同帧下标顺延
        assertEquals(listOf(200L, 201L, 202L), second.map { it.ts })
    }

    @Test
    fun 单条重复更新只刷新时间戳不新增重复行() {
        val first = NotifHistory.merge(emptyList(), listOf("在吗"), 100L)
        val again = NotifHistory.merge(first, listOf("在吗"), 200L)
        assertEquals(1, again.size)
        assertEquals("在吗", again[0].text)
        assertEquals(200L, again[0].ts)
    }

    @Test
    fun 单条新消息追加在末尾且保留旧消息() {
        val first = NotifHistory.merge(emptyList(), listOf("在吗"), 100L)
        val second = NotifHistory.merge(first, listOf("在的"), 200L)
        assertEquals(listOf("在吗", "在的"), second.map { it.text })
    }

    @Test
    fun 倒序快照_最新在前_只追加新增的更新消息() {
        // 已有历史按时间正序 [m1, m2]，新快照按最新在前 [m3, m2, m1]
        val first = NotifHistory.merge(emptyList(), listOf("m1", "m2"), 100L)
        val second = NotifHistory.merge(first, listOf("m3", "m2", "m1"), 200L)
        assertEquals(listOf("m1", "m2", "m3"), second.map { it.text })
    }

    @Test
    fun 补发的旧帧乱序到达时整体按时间重排() {
        val first = NotifHistory.merge(emptyList(), listOf("新消息"), 500L)
        val second = NotifHistory.merge(first, listOf("旧消息"), 100L)
        assertEquals(listOf("旧消息", "新消息"), second.map { it.text })
        assertEquals(listOf(100L, 500L), second.map { it.ts })
    }

    @Test
    fun 超出上限裁剪最旧条目() {
        var list = emptyList<NotifHistory.Entry>()
        for (i in 1..(NotifHistory.MAX_STORE + 5)) {
            list = NotifHistory.merge(list, listOf("m$i"), i * 10L)
        }
        assertEquals(NotifHistory.MAX_STORE, list.size)
        assertEquals("m6", list.first().text)
        assertEquals("m${NotifHistory.MAX_STORE + 5}", list.last().text)
    }

    @Test
    fun 空输入不改变已有历史() {
        val first = NotifHistory.merge(emptyList(), listOf("m1"), 100L)
        val same = NotifHistory.merge(first, emptyList(), 200L)
        assertEquals(first, same)
    }
}
