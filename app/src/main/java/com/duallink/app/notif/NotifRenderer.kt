package com.duallink.app.notif

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.duallink.app.prefs.Prefs.notifAvatarBadge
import com.duallink.app.prefs.Prefs.notifHaptic
import com.duallink.proto.NotifPayload

/**
 * 把对端发来的通知在本机重新发一条。
 *
 * tag 前缀机制（方案 §5.3，借鉴 KDE Connect 的 kdeconnectId:）：
 * 用固定前缀 + 对端通知 id 作为 tag，避免和本机通知 id 冲突，
 * 同时保证同一条通知重复到达时是「更新」而不是「新增」。
 */
object NotifRenderer {

    const val CHANNEL_ID = "duallink_mirror"
    const val TAG_PREFIX = "duallink:"

    /**
     * 渠道配置修订号：渠道一旦存在，Android 不允许程序改震动等策略，
     * 想改只能 delete + create 重建（用户手动改过的渠道设置会被重置，M0 阶段可接受）。
     * 每次调整渠道属性时把这个号加 1，确保老设备上会自动重建一次。
     *
     * rev 2：关闭渠道震动，改由 NotifHaptics 统一控制
     *        （M0 #7 遗留：主机曾出现 App 主动 416ms + 渠道 965ms「双震」）。
     */
    private const val CH_REV_KEY = "channel_rev"
    private const val CH_REV = 2

    fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return

        val sp = ctx.getSharedPreferences("duallink_prefs", Context.MODE_PRIVATE)
        val exists = nm.getNotificationChannel(CHANNEL_ID) != null
        val needRebuild = sp.getInt(CH_REV_KEY, 1) < CH_REV
        if (exists && !needRebuild) return

        // 已存在的旧渠道必须先删掉，否则 create 不会生效
        if (exists) nm.deleteNotificationChannel(CHANNEL_ID)

        val ch = NotificationChannel(
            CHANNEL_ID,
            "来自另一台手机的通知",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "DualLink 把另一台手机的通知镜像到这里"
            // 渠道不震，震动交给 NotifHaptics 显式触发，避免两条震动叠加
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }
        nm.createNotificationChannel(ch)
        sp.edit().putInt(CH_REV_KEY, CH_REV).apply()
    }

    fun post(ctx: Context, p: NotifPayload) {
        ensureChannel(ctx)
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return

        val title = if (p.title.isNotBlank()) p.title else p.app

        // 同一会话（pkg + 对端通知 id）的连续消息按到达累积；一帧里带多行时整批并入。
        val all = historyOf(p)
        val total = all.size
        val latest = all.lastOrNull()?.text ?: if (p.text.isNotBlank()) p.text else title
        // 系统通知卡（InboxStyle）最多铺五六行，条数上限交给点击后的详情页承载。
        val shown = all.takeLast(INBOX_LINES).map { it.text }

        val builder = Notification.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(title)
            // 折叠态直接铺最近两条：用户不想展开也能一眼看到「上一条 + 最新一条」。
            // 展开态由 InboxStyle 给最近 [INBOX_LINES] 条，完整历史用点击进入详情页逐条看。
            .setContentText(collapsedText(shown, latest))
            .setSubText(
                if (total >= 2) "来自 ${p.app} · 共 $total 条 · 点开查看" else "来自 ${p.app}",
            )
            // 回到系统原生样式：只有系统自己渲染的 InboxStyle 才带「更多/展开」入口。
            // 上一版换自定义 RemoteViews 把折叠态撑成两行，系统就不再提供展开入口了
            // （用户反馈「不弹消息进更多消息了」）。
            // 点击进 DualLink 自己的历史详情页，不跳来源 App。
            .setStyle(inboxStyleOf(title, shown, total, latest))
            .setContentIntent(detailIntent(ctx, p, title))
            .setWhen(if (p.ts > 0) p.ts else System.currentTimeMillis())
            .setShowWhen(true)
            .setAutoCancel(true)

        // 方案 B：只补一个 largeIcon 彩色合成图（来源 App 图标 + 聊天头像角标），
        // 不碰 smallIcon / InboxStyle / 点击 / 展开逻辑（RemoteViews 会吃掉系统展开入口，别换）。
        // 总开关关闭时忽略载荷里的头像，只画来源 App 图标（本机偏好，不同步对端）。
        val avatar = if (ctx.notifAvatarBadge) p.avatar else ""
        NotifIcon.largeIcon(ctx, p.pkg, avatar, p.appIcon)?.let { builder.setLargeIcon(it) }

        val n = builder.build()

        // 连发消息时 QQ 会先 remove 再 post：撤下任务还没跑就作废，避免通知闪断
        cancelPendingCancel(p.id)
        nm.notify(TAG_PREFIX + p.id, idFor(p.id), n)

        // 渠道震动在部分 ROM 上会被系统策略拦掉（M0 #7 实测：ColorOS 移植包不震动），
        // 这里再主动震一次，保证「另一台手机来通知」一定有感。
        // 震动做成可关闭（本机意愿），关掉后只发通知不震。
        if (ctx.notifHaptic) {
            NotifHaptics.vibrateOnce(ctx)
        }
    }

    /**
     * 点击镜像通知 → 打开 DualLink 自己的会话历史页。
     *
     * 为什么不再把点击留给系统：系统通知卡最多铺五六行，用户要「点开后一条一条往下看」，
     * 这个条数天花板只能由自己的列表页突破。点击仍然不跳来源 App（用户既有约束）。
     */
    private fun detailIntent(ctx: Context, p: NotifPayload, title: String): PendingIntent {
        val intent = Intent(ctx, MirrorHistoryActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(MirrorHistoryActivity.EXTRA_SESSION, keyOf(p))
            putExtra(MirrorHistoryActivity.EXTRA_TITLE, title)
            putExtra(MirrorHistoryActivity.EXTRA_APP, p.app)
        }
        return PendingIntent.getActivity(
            ctx,
            idFor(p.id),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    // ------------------------------------------------------------ 会话历史

    /**
     * 同一会话最多保留几条。
     *
     * 系统通知卡只能铺五六行（[INBOX_LINES]），但点击进 [MirrorHistoryActivity] 后
     * 用的是自己的列表，能一条一条往下翻，所以存储上限放宽到 [MAX_STORE]。
     * QQ/微信收到新消息会复用同一个通知 key，只留最后一条的话连详情页也翻不出前文，
     * 这里在收端做一次累积（不改协议，老版本对端照样能用）。
     */
    private const val MAX_STORE = 60

    /** 通知卡上最多铺几条（InboxStyle 的实际上限，再多会被系统截断成省略号）。 */
    private const val INBOX_LINES = 6

    /** 同时跟踪的会话数上限，超出按最久未更新淘汰，防止长跑后内存堆积。 */
    private const val MAX_SESSIONS = 128

    /** 撤下通知的延迟窗口：覆盖 QQ/微信「先 remove 再 post」的更新间隔。 */
    private const val CANCEL_DELAY_MS = 800L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val pendingCancels = mutableMapOf<String, Runnable>()

    /** 一条历史消息：正文 + 到达时间（详情页要按时间逐条展示）。 */
    data class Entry(val text: String, val ts: Long)

    /** accessOrder=true：按最近使用排序，便于按 LRU 淘汰。 */
    private val history = object : LinkedHashMap<String, MutableList<Entry>>(16, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, MutableList<Entry>>,
        ): Boolean = size > MAX_SESSIONS
    }

    /** 会话标识：对端包名 + 对端通知 id，同一会话的消息共用一条历史。 */
    fun keyOf(p: NotifPayload): String = "${p.pkg}|${p.id}"

    /** 供详情页读取某会话的全部历史（时间升序，最多 [MAX_STORE] 条）。 */
    fun entriesOf(session: String): List<Entry> = synchronized(history) {
        history[session]?.toList() ?: emptyList()
    }

    /**
     * 把一帧载荷拆成若干行正文。
     *
     * 发送端会把 InboxStyle 的多行正文用 \n 拼进 [NotifPayload.big]，所以先按行拆。
     * 纯数字行一律丢弃：QQ 的聚合通知正文只放未读计数（实测 big/text 就是 "7"），
     * 摊到列表里毫无信息量。一行都不剩时退回标题（形如「17MAX(7条新消息)」），
     * 至少能看出是谁、几条。
     */
    private fun linesOf(p: NotifPayload): List<String> {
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
     * 记录一帧消息并返回该会话最近的存储历史（时间升序，最多 [MAX_STORE] 条）。
     *
     * 一帧可能带多行（对端 InboxStyle 整批），按到达顺序整批并入；
     * 文本没变只更新时间戳：通知被「更新」但正文不动不该多出一行重复内容。
     */
    private fun historyOf(p: NotifPayload): List<Entry> {
        val incoming = linesOf(p)
        if (incoming.isEmpty()) return emptyList()
        val ts = if (p.ts > 0) p.ts else System.currentTimeMillis()

        synchronized(history) {
            val list = history.getOrPut(keyOf(p)) { mutableListOf() }
            incoming.forEachIndexed { i, line ->
                // 同帧多行共用一个 ts，用下标区分先后，排序稳定
                val lineTs = ts + i
                val last = list.lastOrNull()
                if (last != null && last.text == line) {
                    list[list.size - 1] = Entry(line, lineTs)
                } else {
                    list.add(Entry(line, lineTs))
                }
            }
            // 补发的旧帧可能乱序到达，出现倒挂就按时间戳重排
            if (list.size >= 2 && list[list.size - 2].ts > list.last().ts) {
                list.sortBy { it.ts }
            }
            while (list.size > MAX_STORE) list.removeAt(0)
            return list.toList()
        }
    }

    /**
     * 折叠态正文：最近两条按换行拼起来，系统通知卡的正文 TextView 支持多行，
     * 于是不展开也能同时看到「上一条」和「最新一条」。只有一条时就是那一条。
     */
    private fun collapsedText(lines: List<String>, latest: String): String =
        if (lines.size >= 2) lines.takeLast(2).joinToString("\n") else latest

    /**
     * 用系统原生 InboxStyle 呈现历史：折叠态显示最近两条 + 「共 N 条 · 点开查看」，
     * 展开后逐条列出最近 [INBOX_LINES] 条。只有系统渲染的样式才带「更多/展开」入口，
     * 自定义 RemoteViews 会把这层交互吃掉；更多历史走点击后的详情页。
     */
    private fun inboxStyleOf(
        title: String,
        lines: List<String>,
        total: Int,
        latest: String,
    ): Notification.Style =
        if (lines.size >= 2) {
            Notification.InboxStyle()
                .setBigContentTitle(title)
                .setSummaryText("点开查看全部 $total 条")
                .also { style -> lines.takeLast(INBOX_LINES).forEach { style.addLine(it) } }
        } else {
            Notification.BigTextStyle().bigText(latest)
        }

    fun cancel(ctx: Context, p: NotifPayload) {
        cancelById(ctx, p.id)
    }

    /**
     * 按对端通知 id 撤掉镜像。
     *
     * 对账时（阶段三 #8）手里只有 id，拼不出完整 [NotifPayload] ——
     * tag 与通知 id 都只由 id 决定，这里单独开一个入口，避免再造一个假 payload。
     */
    fun cancelById(ctx: Context, notifId: String) {
        // 这里不直接撤，先挂 [CANCEL_DELAY_MS] 的延迟任务：
        // QQ/微信每次更新通知都是「先 onNotificationRemoved、再 onNotificationPosted」，
        // 立刻撤会让镜像通知每来一条新消息就闪断一次，用户正在看展开列表也会被收起来。
        // 期间如果同 id 的新帧到了，[post] 会把任务作废，历史与展开状态都保住。
        val app = ctx.applicationContext
        val task = Runnable { cancelNow(app, notifId) }
        synchronized(pendingCancels) {
            pendingCancels.put(notifId, task)?.let { mainHandler.removeCallbacks(it) }
        }
        mainHandler.postDelayed(task, CANCEL_DELAY_MS)
    }

    private fun cancelNow(ctx: Context, notifId: String) {
        synchronized(pendingCancels) { pendingCancels.remove(notifId) }
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.cancel(TAG_PREFIX + notifId, idFor(notifId))
        // 不在这里清历史：历史交给 MAX_SESSIONS 的 LRU 自然淘汰，
        // 否则「先 remove 再 post」的更新序列会把刚累积的前几条全抹掉。
    }

    private fun cancelPendingCancel(notifId: String) {
        synchronized(pendingCancels) {
            pendingCancels.remove(notifId)?.let { mainHandler.removeCallbacks(it) }
        }
    }

    /** 用 id 的稳定哈希做通知 id，保证同一条通知始终落到同一个槽位。 */
    private fun idFor(notifId: String): Int {
        val h = notifId.hashCode() and 0x7FFFFFFF
        return 1000 + (h % 100000)
    }
}
