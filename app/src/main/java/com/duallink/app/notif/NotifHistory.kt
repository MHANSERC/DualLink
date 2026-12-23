package com.duallink.app.notif

import com.duallink.proto.NotifPayload

/**
 * 镜像通知的「会话归属」与历史合并纯逻辑（不依赖 Android，便于单测）。
 *
 * 背景（2026-12-22 用户反馈「历史消息会参杂在错误的对话里」）：
 * 收端原来用 `pkg|p.id` 当会话键，而部分聊天应用会复用同一个通知 id 给不同会话
 * （或通知 id 相同、标题切到另一个联系人），于是新会话的消息被追加进旧会话的历史；
 * 同时 InboxStyle 每次更新携带整段快照时，原实现只跟「最后一条」比较，会把旧行重复追加。
 *
 * 这里把两件事收成纯函数：
 * 1. [sessionKey]：在 pkg + id 之外再拼上「归一化标题」（去掉 QQ 等标题尾部的
 *    「(N条新消息)」未读角标），同 id 换联系人时自然分桶；
 * 2. [merge]：整段快照按「已有历史尾部 == 新快照前缀」求重叠，只追加新增行，
 *    单条更新仍按原逻辑（同文只更新时间戳），不重复堆积。
 */
object NotifHistory {

    /** 一条历史消息：正文 + 到达时间（详情页要按时间逐条展示）。 */
    data class Entry(val text: String, val ts: Long)

    /** 同一会话最多保留几条（沿用原 NotifRenderer.MAX_STORE，历史行为不变）。 */
    const val MAX_STORE = 60

    /**
     * 标题尾部的未读角标：半角 / 全角括号、方括号都覆盖，
     * 「条新消息 / 条未读消息 / 条未读 / 条消息 / 条」几种写法都能剥掉，可连续去多次。
     */
    private val UNREAD_SUFFIX = Regex(
        """\s*[\(（\[【]\s*[0-9０-９]+\s*条\s*(?:新消息|未读消息|未读|消息)?\s*[\)）\]】]\s*$"""
    )

    /**
     * 归一化会话标题：去掉聊天应用拼在标题尾部的未读角标。
     * 例：「17MAX(7条新消息)」→「17MAX」；「群聊（2条未读）」→「群聊」；普通标题原样保留。
     */
    fun normalizeTitle(raw: String): String {
        var t = raw.trim()
        while (true) {
            val next = UNREAD_SUFFIX.replace(t, "").trim()
            if (next == t) break
            t = next
        }
        return t
    }

    /**
     * 会话标识：`pkg|id|归一化标题`。
     *
     * 为什么不只用 pkg|id：同一条通知槽位被应用切给另一个联系人时，消息会串进上一个会话；
     * 为什么还要保留 id：两个不同联系人同名（不同 id）时不能并到同一个历史桶。
     * 标题为空（极少数无标题通知）时退回 `pkg|id`。
     */
    fun sessionKey(p: NotifPayload): String {
        val name = normalizeTitle(p.title)
        return if (name.isEmpty()) "${p.pkg}|${p.id}" else "${p.pkg}|${p.id}|$name"
    }

    /**
     * 把一帧载荷拆成若干行正文（原 NotifRenderer.linesOf 逻辑原样迁入）：
     * 发送端把 InboxStyle 多行正文用 \n 拼进 [NotifPayload.big]，这里先按行拆，再接上 [NotifPayload.text]。
     * 纯数字行一律丢弃（QQ 的聚合通知正文只放未读计数，摊到列表里毫无信息量）。
     * 一行都不剩时退回标题（形如「17MAX(7条新消息)」，至少能看出是谁、几条）。
     */
    fun linesOf(p: NotifPayload): List<String> {
        val out = mutableListOf<String>()
        val raw = p.big.split('\n') + p.text
        for (item in raw) {
            val t = item.trim()
            if (t.isEmpty()) continue
            if (t.all { it.isDigit() }) continue
            if (out.any { it == t }) continue
            out.add(t)
        }
        if (out.isEmpty()) {
            val t = p.title.trim()
            if (t.isNotEmpty()) out.add(t)
        }
        return out
    }

    /**
     * 把新到的一帧正文并入已有历史，返回合并后的列表（时间升序，最多 [MAX_STORE] 条）。
     *
     * 合并规则：
     * 1. 空历史：整批按到达顺序写入，同帧多行共用 ts + 下标区分先后；
     * 2. 整段快照（时间正序）：找「已有历史尾部 == 新快照前缀」的最大重叠，只追加未出现的尾部，
     *    整段都见过时只刷新对应行的时间戳；兼容「最新在前」的倒序快照（倒过来再对一次）；
     * 3. 单条更新：与最后一条同文时只刷新最后一条的时间戳，不新增重复行；
     * 4. 补发的旧帧可能乱序到达：出现时间倒挂就整体按 ts 重排；最后裁到 [MAX_STORE]。
     */
    fun merge(existing: List<Entry>, incoming: List<String>, ts: Long): List<Entry> {
        if (incoming.isEmpty()) return existing

        val list = existing.toMutableList()
        if (list.isEmpty()) {
            incoming.forEachIndexed { i, line -> list.add(Entry(line, ts + i)) }
            return trim(list)
        }

        // 先按时间正序找重叠；找不到且是多行快照时，再按倒序试一次
        var overlap = overlapSize(list, incoming)
        var ordered = incoming
        if (overlap == 0 && incoming.size >= 2) {
            val reversed = incoming.asReversed()
            val ro = overlapSize(list, reversed)
            if (ro > 0) {
                overlap = ro
                ordered = reversed
            }
        }

        if (overlap > 0) {
            // 重叠部分已在历史里：刷新它们的时间戳（同文更新不新增行），只追加后面的新行
            val start = list.size - overlap
            ordered.forEachIndexed { i, line ->
                val idx = start + i
                if (idx < list.size) {
                    list[idx] = Entry(line, ts + i)
                } else {
                    list.add(Entry(line, ts + i))
                }
            }
        } else {
            incoming.forEachIndexed { i, line -> list.add(Entry(line, ts + i)) }
        }

        // 补发的旧帧可能乱序到达，出现倒挂就按时间戳重排（稳定排序）
        if (list.size >= 2 && (1 until list.size).any { list[it - 1].ts > list[it].ts }) {
            list.sortBy { it.ts }
        }
        return trim(list)
    }

    /** 已有历史尾部与新快照前缀的最大重叠长度（0 表示没有重叠）。 */
    private fun overlapSize(list: List<Entry>, incoming: List<String>): Int {
        val max = minOf(incoming.size, list.size)
        for (k in max downTo 1) {
            var ok = true
            for (i in 0 until k) {
                if (list[list.size - k + i].text != incoming[i]) {
                    ok = false
                    break
                }
            }
            if (ok) return k
        }
        return 0
    }

    private fun trim(list: MutableList<Entry>): List<Entry> {
        while (list.size > MAX_STORE) list.removeAt(0)
        return list.toList()
    }
}
