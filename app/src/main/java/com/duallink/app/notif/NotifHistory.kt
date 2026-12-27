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
 * 1. [sessionKey]：按「来源包名 + 归一化标题」（去掉 QQ 等标题尾部的「(N条新消息)」未读角标、
 *    去掉首尾空白）定位会话；同一通知槽位切联系人时标题变了自然分桶，同一会话换通知 id 也仍归同一会话；
 * 2. [merge]：整段快照按「已有历史尾部 == 新快照前缀」求重叠，只追加新增行，
 *    单条更新仍按原逻辑（同文只更新时间戳），不重复堆积。
 *
 * 2026-12-26 真机修复「同一群聊被拆成多条会话」：ColorOS 17 上 QQ 每个群消息都单独发一条
 * 通知、通知 id 每条都不同（`sbn.key` 的 id 段随机递增，标题相同），按 `pkg|id|标题` 分桶会把
 * 同一个群拆成一堆单条会话。会话身份改为只看「应用 + 标题」，不再把不可靠的通知 id 放进键。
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
     * 会话标识：`pkg|归一化标题`（标题为空时退回 `pkg|id`）。
     *
     * 为什么不把通知 id 放进会话键：
     * - 2026-12-22 的问题（同一通知槽位被应用切给另一个联系人，消息串进旧会话）由「带上标题」
     *   就能解决，同 id 换标题自然分到不同键，不依赖 id；
     * - 2026-12-26 真机（ColorOS 17 + QQ 群聊）同一个群被拆成多条会话：QQ 每条群消息都单独发一条
     *   通知，`sbn.key` 里的通知 id 每条都不同、标题相同——把 id 放进键必然「一条消息一个会话」。
     *   会话身份只能是「应用 + 会话标题」，同标题的消息才应并进同一段历史。
     * 代价：同一应用下两个恰好同名的会话会共用一段历史（通知 id 不可靠后没有额外信息可区分）。
     * 标题为空（极少数无标题通知）仍退回 `pkg|id`，避免把所有无标题通知并成一锅。
     */
    fun sessionKey(p: NotifPayload): String {
        val name = normalizeTitle(p.title)
        return if (name.isEmpty()) "${p.pkg}|${p.id}" else "${p.pkg}|$name"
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

    // ------------------------------------------------------------ 历史消息页（会话列表）

    /**
     * 会话展示元信息：来源应用包名 + 应用显示名 + 会话标题（标题已归一化）+ 图标原始串。
     *
     * 为什么不直接从会话键拆：会话键里的标题是归一化后的标题，应用显示名（QQ / 微信）不在键里；
     * 收端在记录历史时顺手存一份，列表页就不必再猜应用名。
     *
     * [appIcon] / [avatar] 与 [NotifPayload.appIcon] / [NotifPayload.avatar] 同义（Base64 PNG）：
     * 像通知卡的 largeIcon 一样保留来源图标（本机装了该应用时优先用本机图标，没装时用这里的来源图标兜底），
     * 有会话头像时再叠角标；`NotifIcon.largeIcon` 负责合成与缓存。
     */
    data class SessionMeta(
        val pkg: String,
        val app: String,
        val title: String,
        val appIcon: String = "",
        val avatar: String = "",
    )

    /**
     * 历史消息页的一行：一个会话（来源应用 + 标题 + 图标）与它按时间升序排列的全部消息。
     * [lastTs] 用于列表排序（最近活跃的会话排在最前）。
     */
    data class Session(
        val key: String,
        val pkg: String,
        val app: String,
        val title: String,
        val entries: List<Entry>,
        val appIcon: String = "",
        val avatar: String = "",
    ) {
        val lastTs: Long get() = entries.lastOrNull()?.ts ?: 0L
    }

    /**
     * 从会话键兜底还原展示信息：只会认出第一部分（包名）。
     *
     * 会话键是 `pkg|归一化标题`（无标题通知是 `pkg|通知id`），标题本身可能含竖线（如 QQ 群名
     * 「烛枫公会| 活跃用户总群」）、通知 id 也可能含竖线，不能按竖线切出标题；
     * 应用名与标题统一由 [NotifRenderer] 记录历史时写入的元信息提供，这里只给没有元信息时的最低兜底。
     */
    fun metaFromKey(key: String): SessionMeta {
        val pkg = key.substringBefore('|').trim()
        return SessionMeta(pkg = pkg, app = pkg, title = "")
    }

    /**
     * 把「会话键 → 条目列表」和「会话键 → 元信息」整理成历史消息页的列表快照：
     * - 空条目会话不展示（不可能有内容可看）；
     * - 元信息缺失 / 应用名为空 / 标题为空逐级兜底（应用名 → 包名，标题 → 包名 → 「未命名会话」）；
     * - 按最近一条消息时间倒序（最新会话在前）；同时间按条数多者在前，再按会话键保证稳定；
     * - 返回全新列表与条目副本，调用方随便改都行。
     */
    fun sessionsOf(
        history: Map<String, List<Entry>>,
        metas: Map<String, SessionMeta> = emptyMap(),
    ): List<Session> =
        history.mapNotNull { (key, entries) ->
            if (entries.isEmpty()) return@mapNotNull null
            val fallback = metaFromKey(key)
            val meta = metas[key]
            val pkg = meta?.pkg?.takeIf { it.isNotBlank() } ?: fallback.pkg
            val app = meta?.app?.takeIf { it.isNotBlank() } ?: pkg
            val title = meta?.title?.takeIf { it.isNotBlank() }
                ?: fallback.title.takeIf { it.isNotBlank() }
                ?: pkg.takeIf { it.isNotBlank() }
                ?: "未命名会话"
            Session(
                key = key,
                pkg = pkg,
                app = app,
                title = title,
                entries = entries.toList(),
                appIcon = meta?.appIcon.orEmpty(),
                avatar = meta?.avatar.orEmpty(),
            )
        }.sortedWith(
            compareByDescending<Session> { it.lastTs }
                .thenByDescending { it.entries.size }
                .thenBy { it.key }
        )

    /**
     * 从历史表里删掉一个会话（就地修改 [history]），返回是否真的删掉了。
     *
     * 历史消息二级页左滑删除走这里（[NotifRenderer.removeSession] 在历史锁内调用，同时清元信息、刷版本号）：
     * - 只删本机内存里的这一段会话历史，不碰通知栏里的镜像通知，也不通知对端 / 不动对账账本；
     * - 键为空白、或会话本来就不存在（已删过 / 已被 LRU 淘汰）时返回 false 且不动表，
     *   调用方据此不刷新界面、不重复计数；
     * - 同一会话之后再来新消息，会重新建一段只含新消息的历史。
     */
    fun removeSession(history: MutableMap<String, MutableList<Entry>>, key: String): Boolean {
        if (key.isBlank()) return false
        return history.remove(key) != null
    }
}
