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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.duallink.app.otp.OtpCopier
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

        // 验证码识别（「验证码复制」模块）：只在标题 + 最新一条正文里找；模块停用时不识别、
        // 不挂按钮（见 OtpCopier.isAvailable）。命中后：
        // ① 副标题直接带上验证码——通知折叠时也能一眼看到「验证码 322261」，不会以为没识别；
        // ② 通知动作区加「复制验证码 322261」按钮（Android 12+ 需展开通知可见）；
        // ③ 通知落定后按模块开关尝试自动写入剪贴板。
        val otp = if (OtpCopier.isAvailable(ctx)) OtpCode.detect(title, latest) else null
        val subText = when {
            otp != null && total >= 2 -> "来自 ${p.app} · 验证码 $otp · 共 $total 条"
            otp != null -> "来自 ${p.app} · 验证码 $otp"
            total >= 2 -> "来自 ${p.app} · 共 $total 条 · 点开查看"
            else -> "来自 ${p.app}"
        }

        val builder = Notification.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(title)
            // 折叠态直接铺最近两条：用户不想展开也能一眼看到「上一条 + 最新一条」。
            // 展开态由 InboxStyle 给最近 [INBOX_LINES] 条，完整历史用点击进入详情页逐条看。
            .setContentText(collapsedText(shown, latest))
            .setSubText(subText)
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
        if (otp != null) builder.addAction(OtpCopier.action(ctx, otp, p.id))

        val n = builder.build()

        // 连发消息时 QQ 会先 remove 再 post：撤下任务还没跑就作废，避免通知闪断
        cancelPendingCancel(p.id)
        nm.notify(TAG_PREFIX + p.id, idFor(p.id), n)

        // 自动复制验证码放在 notify 之后：若复制成功且开了「复制后撤掉镜像通知」，
        // 此时通知已在通知栏里，dismissNow 才能立刻把它收起（先撤再发会白撤）。
        if (otp != null) OtpCopier.autoCopyIfEnabled(ctx, otp, p.id, p.ts)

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
        val intent = historyIntent(ctx, keyOf(p), title, p.app)
        return PendingIntent.getActivity(
            ctx,
            idFor(p.id),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /**
     * 打开某会话历史页的 Intent。
     *
     * 点击镜像通知与点击主页「历史消息」里的会话共用这一个入口：同样的 extras、同样的
     * NEW_TASK —— 配合 [MirrorHistoryActivity] 的独立 taskAffinity，历史页落在自己的任务里，
     * 看完按返回回到点开前的界面（与点通知打开时完全一致的效果）。
     */
    fun historyIntent(ctx: Context, session: String, title: String, app: String): Intent =
        Intent(ctx, MirrorHistoryActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(MirrorHistoryActivity.EXTRA_SESSION, session)
            putExtra(MirrorHistoryActivity.EXTRA_TITLE, title)
            putExtra(MirrorHistoryActivity.EXTRA_APP, app)
        }

    // ------------------------------------------------------------ 会话历史

    /** 通知卡上最多铺几条（InboxStyle 的实际上限，再多会被系统截断成省略号）。 */
    private const val INBOX_LINES = 6

    /**
     * 同时跟踪的会话数上限，超出按最久未更新淘汰，防止长跑后内存堆积。
     */
    private const val MAX_SESSIONS = 128

    /** 撤下通知的延迟窗口：覆盖 QQ/微信「先 remove 再 post」的更新间隔。 */
    private const val CANCEL_DELAY_MS = 800L

    private val mainHandler = Handler(Looper.getMainLooper())
    private val pendingCancels = mutableMapOf<String, Runnable>()

    /**
     * 历史版本号（Compose 可观察状态）：每记录一帧历史就自增一次。
     * 主页「历史消息」卡片与历史消息页读它触发刷新 —— 通知一到就更新，不必轮询。
     */
    var historyVersion by mutableIntStateOf(0)
        private set

    /** 会话展示元信息（应用名 / 会话标题）；与 [history] 同生命周期，会话被 LRU 淘汰时一并清掉。 */
    private val metas = HashMap<String, NotifHistory.SessionMeta>()

    /** accessOrder=true：按最近使用排序，便于按 LRU 淘汰。 */
    private val history = object : LinkedHashMap<String, MutableList<NotifHistory.Entry>>(16, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, MutableList<NotifHistory.Entry>>,
        ): Boolean {
            if (size > MAX_SESSIONS) {
                metas.remove(eldest.key)
                return true
            }
            return false
        }
    }

    /**
     * 会话标识：`pkg|归一化标题`（无标题时 `pkg|id`，见 [NotifHistory.sessionKey]）。
     *
     * 2026-12-22 修复「历史消息串进错误对话」：原来只用 `pkg|id`，部分聊天应用会把同一个
     * 通知 id 切给不同联系人使用；带上归一化标题后同 id 换联系人自然分桶，标题里的
     * 「(N条新消息)」角标变化会被归一化掉。
     *
     * 2026-12-26 修复「同一个群聊被拆成多条会话」：ColorOS 17 上 QQ 每个群消息都单独发通知、
     * 通知 id 每条都不同、标题相同；键里不再放通知 id，只按「应用 + 归一化标题」归并。
     */
    fun keyOf(p: NotifPayload): String = NotifHistory.sessionKey(p)

    /** 供详情页读取某会话的全部历史（时间升序，最多 [NotifHistory.MAX_STORE] 条）。 */
    fun entriesOf(session: String): List<NotifHistory.Entry> = synchronized(history) {
        history[session]?.toList() ?: emptyList()
    }

    /**
     * 历史消息页用：一次取回全部会话的快照，按最近一条消息时间倒序（最新会话在前）。
     * 与 [entriesOf] 共用同一把锁，不会读到写到一半的列表。
     */
    fun sessions(): List<NotifHistory.Session> = synchronized(history) {
        NotifHistory.sessionsOf(history, metas)
    }

    /**
     * 某会话的展示元信息（含来源图标原始串）：会话历史页顶部据此画出与通知卡一致的来源图标。
     * 进程重启 / 会话被 LRU 淘汰后返回 null，页面退化为不显示图标而不是崩。
     */
    fun metaOf(session: String): NotifHistory.SessionMeta? = synchronized(history) {
        metas[session]
    }

    /**
     * 删除某个会话的全部历史（历史消息二级页左滑删除）。
     *
     * 只动本机内存：该会话的历史条目与展示元信息一并清掉，并自增 [historyVersion] 让主页
     * 「历史消息」卡片与二级页刷新。不撤通知栏里正在显示的镜像通知，也不通知对端 / 不动对账账本。
     * 返回是否真的删掉了：会话不存在（已删过 / 已被 LRU 淘汰）或键为空白时返回 false，不刷版本号。
     *
     * 同一会话之后再来新消息时，[historyOf] 的 getOrPut 会重新建一段空历史，从新消息开始累积。
     */
    fun removeSession(session: String): Boolean {
        synchronized(history) {
            if (!NotifHistory.removeSession(history, session)) return false
            metas.remove(session)
            historyVersion++
            return true
        }
    }

    /**
     * 记录一帧消息并返回该会话最近的存储历史（时间升序，最多 [NotifHistory.MAX_STORE] 条）。
     *
     * 合并细节全部收在纯逻辑 [NotifHistory.merge]：整段 InboxStyle 快照只追加新增行，
     * 单条更新同文只刷新时间戳，不重复堆积。
     */
    private fun historyOf(p: NotifPayload): List<NotifHistory.Entry> {
        val incoming = NotifHistory.linesOf(p)
        if (incoming.isEmpty()) return emptyList()
        val ts = if (p.ts > 0) p.ts else System.currentTimeMillis()

        synchronized(history) {
            val key = keyOf(p)
            // 展示元信息随手更新：应用名取载荷里的来源应用，标题与键走同一个归一化；
            // 来源图标 / 会话头像像通知卡一样保留下来（后续帧没带图标时沿用上次非空值）
            val prevMeta = metas[key]
            metas[key] = NotifHistory.SessionMeta(
                pkg = p.pkg,
                app = p.app.trim(),
                title = NotifHistory.normalizeTitle(p.title),
                appIcon = p.appIcon.ifBlank { prevMeta?.appIcon.orEmpty() },
                avatar = p.avatar.ifBlank { prevMeta?.avatar.orEmpty() },
            )
            val list = history.getOrPut(key) { mutableListOf() }
            val merged = NotifHistory.merge(list, incoming, ts)
            list.clear()
            list.addAll(merged)
            historyVersion++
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
        dismissNow(ctx, notifId)
    }

    /**
     * 立即撤掉某条镜像通知（不延迟、不取消待撤任务）。
     *
     * 给「验证码复制」模块的「复制成功后撤掉镜像通知」开关用：复制成功那一刻就要收起，
     * 不能走 [cancelById] 的 800ms 延迟窗口（那是给 QQ「先 remove 再 post」防闪断用的）。
     * 只撤通知栏这一条，历史记录照旧留在内存里（历史消息页仍能看到原文）。
     */
    fun dismissNow(ctx: Context, notifId: String) {
        synchronized(pendingCancels) {
            pendingCancels.remove(notifId)?.let { mainHandler.removeCallbacks(it) }
        }
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.cancel(TAG_PREFIX + notifId, idFor(notifId))
        // 镜像通知被撤掉（对端删除 / 复制成功后撤掉）时，把该通知的验证码兜底提示一并收掉
        OtpCopier.onMirrorRemoved(ctx, notifId)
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
