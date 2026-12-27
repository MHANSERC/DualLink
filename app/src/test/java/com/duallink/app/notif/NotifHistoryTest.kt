package com.duallink.app.notif

import com.duallink.proto.NotifPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
 * 4. 历史合并（整段快照不重复、单条重复只刷新时间、倒序快照、乱序补发重排、条数上限）；
 * 5. 历史消息页会话快照（排序、兜底、图标/头像）与左滑删除（只删目标会话、空键/不存在/重复删除、删后重建）。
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
    fun 同名不同通知id仍并进同一会话_QQ每条群消息都是独立通知id() {
        // 2026-12-26 真机（ColorOS 17 + QQ 群聊）：每条群消息单独发一条通知、通知 id 每条都不同、
        // 标题相同（还带尾部空格 / 未读角标）——必须归到同一个会话，不能一条消息一个会话
        val a = NotifHistory.sessionKey(
            payload(
                id = "0|com.tencent.mobileqq|1799383665|null|10373",
                title = "烛枫公会| 活跃用户总群 ",
            )
        )
        val b = NotifHistory.sessionKey(
            payload(
                id = "0|com.tencent.mobileqq|1799383667|null|10373",
                title = "烛枫公会| 活跃用户总群",
            )
        )
        val c = NotifHistory.sessionKey(
            payload(
                id = "0|com.tencent.mobileqq|1799385575|null|10373",
                title = "烛枫公会| 活跃用户总群(3条新消息)",
            )
        )
        assertEquals(a, b)
        assertEquals(a, c)
        assertTrue(a.contains("烛枫公会| 活跃用户总群"))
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

    // ------------------------------------------------------------ 历史消息页会话快照（2026-12-26）

    @Test
    fun 会话快照_按最近消息时间倒序_空会话不展示() {
        val history = mapOf(
            "com.a|1|旧会话" to listOf(NotifHistory.Entry("旧", 100L)),
            "com.b|2|新会话" to listOf(
                NotifHistory.Entry("新1", 200L),
                NotifHistory.Entry("新2", 300L),
            ),
            "com.c|3|空会话" to emptyList(),
        )
        val metas = mapOf(
            "com.a|1|旧会话" to NotifHistory.SessionMeta("com.a", "应用A", "旧会话"),
            "com.b|2|新会话" to NotifHistory.SessionMeta("com.b", "应用B", "新会话"),
        )
        val out = NotifHistory.sessionsOf(history, metas)
        assertEquals(listOf("com.b|2|新会话", "com.a|1|旧会话"), out.map { it.key })
        assertEquals(listOf("应用B", "应用A"), out.map { it.app })
        assertEquals(listOf("com.b", "com.a"), out.map { it.pkg })
        assertEquals(listOf("新1", "新2"), out[0].entries.map { it.text })
        assertEquals(300L, out[0].lastTs)
        assertEquals(100L, out[1].lastTs)
    }

    @Test
    fun 元信息缺失时从会话键兜底到包名() {
        val history = mapOf(
            "com.tencent.mobileqq|0|张三" to listOf(NotifHistory.Entry("在吗", 100L)),
            "com.tencent.mm|1" to listOf(NotifHistory.Entry("没有标题", 90L)),
        )
        val out = NotifHistory.sessionsOf(history)
        // 会话键里的标题不可靠解析（通知 id 本身带竖线），没有元信息时应用名与标题都退回包名
        assertEquals("com.tencent.mobileqq", out[0].pkg)
        assertEquals("com.tencent.mobileqq", out[0].app)
        assertEquals("com.tencent.mobileqq", out[0].title)
        assertEquals("com.tencent.mm", out[1].pkg)
        assertEquals("com.tencent.mm", out[1].app)
        assertEquals("com.tencent.mm", out[1].title)
    }

    @Test
    fun 元信息字段为空时逐级兜底到包名() {
        val history = mapOf(
            "com.x|1|标题" to listOf(NotifHistory.Entry("a", 100L)),
            "com.y|2" to listOf(NotifHistory.Entry("b", 90L)),
        )
        val metas = mapOf(
            // 包名 / 应用名 / 标题全空：都从会话键的包名兜底
            "com.x|1|标题" to NotifHistory.SessionMeta("", "", ""),
            // 标题为空：标题退回包名
            "com.y|2" to NotifHistory.SessionMeta("com.y", "", ""),
        )
        val out = NotifHistory.sessionsOf(history, metas)
        assertEquals("com.x", out[0].pkg)
        assertEquals("com.x", out[0].app)
        assertEquals("com.x", out[0].title)
        assertEquals("com.y", out[1].pkg)
        assertEquals("com.y", out[1].app)
        assertEquals("com.y", out[1].title)
    }

    @Test
    fun 包名与标题都取不到时标题退回未命名会话() {
        val out = NotifHistory.sessionsOf(mapOf("" to listOf(NotifHistory.Entry("孤立消息", 1L))))
        assertEquals(1, out.size)
        assertEquals("", out[0].pkg)
        assertEquals("未命名会话", out[0].title)
        assertEquals(listOf("孤立消息"), out[0].entries.map { it.text })
    }

    @Test
    fun 通知id自带竖线时仍只从会话键取包名_标题由元信息原样提供() {
        // 默认 payload 的 id 本身就是 QQ 那种带竖线的 "0|com.tencent.mobileqq|100|null|10234"
        val key = NotifHistory.sessionKey(payload(pkg = "com.tencent.mobileqq", title = "A|B"))
        val meta = NotifHistory.metaFromKey(key)
        assertEquals("com.tencent.mobileqq", meta.pkg)
        assertEquals("com.tencent.mobileqq", meta.app)
        // 不能按竖线切标题：通知 id 里的竖线会把标题带偏，这里宁可为空
        assertEquals("", meta.title)

        // 标题（含竖线）由记录历史时的元信息提供，不截断
        val out = NotifHistory.sessionsOf(
            mapOf(key to listOf(NotifHistory.Entry("hi", 1L))),
            mapOf(key to NotifHistory.SessionMeta("com.tencent.mobileqq", "QQ", "A|B")),
        )
        assertEquals("A|B", out[0].title)
        assertEquals("QQ", out[0].app)
    }

    @Test
    fun 同时间按条数多者在前_再按会话键稳定排序() {
        val sameTs = 500L
        val history = mapOf(
            "com.c|1|三条" to listOf(
                NotifHistory.Entry("a", sameTs - 2),
                NotifHistory.Entry("b", sameTs - 1),
                NotifHistory.Entry("c", sameTs),
            ),
            "com.b|2|一条" to listOf(NotifHistory.Entry("x", sameTs)),
            "com.a|3|一条" to listOf(NotifHistory.Entry("y", sameTs)),
        )
        val out = NotifHistory.sessionsOf(history)
        assertEquals(
            listOf("com.c|1|三条", "com.a|3|一条", "com.b|2|一条"),
            out.map { it.key },
        )
    }

    @Test
    fun 会话快照返回副本_与内部列表不共享() {
        val live = mutableListOf(NotifHistory.Entry("旧消息", 100L))
        val history = mapOf("com.a|1|张三" to live)
        val out = NotifHistory.sessionsOf(history)
        // 之后内部历史继续追加/替换，已取出的快照不变
        live.add(NotifHistory.Entry("新消息", 200L))
        assertEquals(listOf("旧消息"), out[0].entries.map { it.text })
    }

    @Test
    fun 会话快照带出来源图标与会话头像_缺失时为空串() {
        val history = mapOf(
            "com.tencent.mobileqq|0|张三" to listOf(NotifHistory.Entry("在吗", 100L)),
            "com.tencent.mm|1|项目群" to listOf(NotifHistory.Entry("收到", 90L)),
        )
        val metas = mapOf(
            "com.tencent.mobileqq|0|张三" to NotifHistory.SessionMeta(
                pkg = "com.tencent.mobileqq",
                app = "QQ",
                title = "张三",
                appIcon = "ICON_B64",
                avatar = "AVATAR_B64",
            ),
            // 元信息里没带图标：快照字段为空串，UI 走 NotifIcon 的本机图标 / 自身图标兜底
            "com.tencent.mm|1|项目群" to NotifHistory.SessionMeta(
                pkg = "com.tencent.mm",
                app = "微信",
                title = "项目群",
            ),
        )
        val out = NotifHistory.sessionsOf(history, metas)
        assertEquals("ICON_B64", out[0].appIcon)
        assertEquals("AVATAR_B64", out[0].avatar)
        assertEquals("", out[1].appIcon)
        assertEquals("", out[1].avatar)
    }

    @Test
    fun 空历史返回空列表() {
        assertTrue(NotifHistory.sessionsOf(emptyMap()).isEmpty())
        assertTrue(
            NotifHistory.sessionsOf(mapOf("com.a|1|张三" to emptyList())).isEmpty()
        )
    }

    // ------------------------------------------------------------ 左滑删除会话（2026-12-27）

    private fun mutableHistory(
        vararg pairs: Pair<String, List<NotifHistory.Entry>>,
    ): MutableMap<String, MutableList<NotifHistory.Entry>> {
        val out = LinkedHashMap<String, MutableList<NotifHistory.Entry>>()
        for ((k, v) in pairs) out[k] = v.toMutableList()
        return out
    }

    @Test
    fun 删除会话_只删目标会话其余会话与内容保留() {
        val history = mutableHistory(
            "com.tencent.mobileqq|张三" to listOf(NotifHistory.Entry("在吗", 100L)),
            "com.tencent.mm|项目群" to listOf(
                NotifHistory.Entry("收到", 200L),
                NotifHistory.Entry("马上到", 300L),
            ),
        )
        assertTrue(NotifHistory.removeSession(history, "com.tencent.mobileqq|张三"))
        assertEquals(listOf("com.tencent.mm|项目群"), history.keys.toList())
        val out = NotifHistory.sessionsOf(history)
        assertEquals(1, out.size)
        assertEquals("com.tencent.mm|项目群", out[0].key)
        assertEquals(listOf("收到", "马上到"), out[0].entries.map { it.text })
    }

    @Test
    fun 删除不存在的会话或空键_返回false且不改表() {
        val history = mutableHistory("com.a|张三" to listOf(NotifHistory.Entry("hi", 1L)))
        assertFalse(NotifHistory.removeSession(history, "com.a|不存在"))
        assertFalse(NotifHistory.removeSession(history, ""))
        assertFalse(NotifHistory.removeSession(history, "   "))
        assertEquals(listOf("com.a|张三"), history.keys.toList())
        assertEquals(listOf("hi"), history["com.a|张三"]?.map { it.text })
    }

    @Test
    fun 重复删除同一会话_第二次返回false() {
        val history = mutableHistory("com.a|张三" to listOf(NotifHistory.Entry("hi", 1L)))
        assertTrue(NotifHistory.removeSession(history, "com.a|张三"))
        assertFalse(NotifHistory.removeSession(history, "com.a|张三"))
        assertTrue(history.isEmpty())
    }

    @Test
    fun 删掉最后一个会话后快照为空_空表上删除安全返回false() {
        val history = mutableHistory("com.a|张三" to listOf(NotifHistory.Entry("hi", 1L)))
        assertTrue(NotifHistory.removeSession(history, "com.a|张三"))
        assertTrue(NotifHistory.sessionsOf(history).isEmpty())
        assertFalse(NotifHistory.removeSession(history, "com.a|张三"))
        // 空历史表上删除任何键都安全返回 false，不抛异常
        assertFalse(NotifHistory.removeSession(linkedMapOf(), "com.a|张三"))
    }

    @Test
    fun 删除后同一会话再来新消息_从新消息重新累积() {
        val history = mutableHistory("com.a|张三" to listOf(NotifHistory.Entry("旧消息", 100L)))
        assertTrue(NotifHistory.removeSession(history, "com.a|张三"))
        // 模拟 NotifRenderer.historyOf：getOrPut 新建空列表再按原 merge 规则合并
        val fresh = history.getOrPut("com.a|张三") { mutableListOf() }
        val merged = NotifHistory.merge(fresh, listOf("新消息"), 500L)
        assertEquals(listOf("新消息"), merged.map { it.text })
        assertEquals(500L, merged[0].ts)
    }
}
