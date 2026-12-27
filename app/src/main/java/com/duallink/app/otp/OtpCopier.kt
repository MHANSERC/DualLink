package com.duallink.app.otp

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.duallink.app.R
import com.duallink.app.clip.ClipSync
import com.duallink.app.link.LinkHub
import com.duallink.app.module.ModuleRegistry
import com.duallink.app.module.builtin.OtpModule
import com.duallink.app.notif.NotifRenderer
import com.duallink.app.rom.OverlayAccess

/**
 * 镜像通知验证码的复制入口（可选开关、写入剪贴板、复制后撤通知、失败兜底提示）。
 *
 * 归属「验证码复制」模块（[OtpModule]）：模块停用时 [isAvailable] 为 false，
 * 镜像通知不挂「复制验证码」按钮、也不自动复制；和「剪贴板同步」模块互不影响
 * （只复用 [ClipSync] 里的剪贴板写入与回读校验工具，不经过剪贴板同步的帧路由与开关）。
 *
 * 写入剪贴板沿用剪贴板同步踩出来的兜底链：
 * 1. 直接写 + 回读/变更回调校验（[ClipSync.writeObserved]）；
 * 2. 未确认时拉起透明页 [OtpCopyActivity] 抢焦点补写；
 * 3. 透明页也被系统「后台弹出界面」/BAL 拦下时（ColorOS 未授权「显示在其他应用上层」时
 *    后台写入会被 AppOps 拦掉、后台弹页也被 BAL 拦掉），发一条安静的「已识别验证码」
 *    提示通知：点一下（用户手势）就走透明页写入，不会出现「识别了但完全没动静」。
 * 写入默认与普通剪贴板文本一致（不打敏感标记，键盘候选条可见）；模块设置打开
 * 「验证码剪贴板标记为敏感内容」后才打系统敏感标记。日志只记位数不记验证码内容。
 */
object OtpCopier {

    /** 通知动作标题前缀；后面接验证码本身，用户一眼能确认复制的是哪一个码。 */
    private const val ACTION_TITLE_PREFIX = "复制验证码 "

    /** 后台自动拉起透明页的看门狗：到点没回来就降级为可点击的提示通知。 */
    private const val LAUNCH_TIMEOUT_MS = 2000L

    /** 兜底提示通知：独立渠道，避免和镜像通知的渠道策略互相影响。 */
    private const val CH_ID_NOTICE = "duallink_otp"
    private const val NOTIF_ID_NOTICE = 3001

    /** 兜底提示通知 contentIntent / 动作的请求码，与镜像通知动作（按 notifId 哈希）错开。 */
    private const val NOTICE_REQUEST_CODE = 6401

    private val main = Handler(Looper.getMainLooper())

    /**
     * 同一条镜像通知（同一时间戳）+ 同一个验证码只自动复制一次。
     *
     * 通知被同一 id 更新（例如来源 App 重发/补充内容）会再次进入 NotifRenderer.post，
     * 不记这一笔就会反复重写剪贴板，盖掉用户刚复制的东西。
     * 但「同一会话又来了一条同样内容的验证码」（新消息，type ts 变了）必须重新复制——
     * 之前按 id+code 去重会把它当成重复帧跳过，用户体感就是「偶尔识别不到」。
     */
    private var lastAutoKey: String? = null

    /** 后台自动拉起透明页的看门狗。 */
    private var watchdog: Runnable? = null

    /** 后台自动补写期间记住当前请求：看门狗到点或页面失败时据此弹兜底提示。 */
    private var pendingAuto: PageReq? = null

    /** 兜底提示通知对应的镜像通知 id；镜像通知被撤掉时顺手清掉提示，避免留下旧码。 */
    private var noticeNotifId: String? = null

    private data class PageReq(val code: String, val notifId: String)

    /** 本模块是否启用（模块停用即不识别、不挂按钮、不自动复制）。 */
    fun isAvailable(ctx: Context): Boolean = ModuleRegistry.isEnabled(ctx, OtpModule.MODULE_ID)

    /**
     * 构造通知上的「复制验证码 123456」动作。
     *
     * PendingIntent 落点是透明 Activity（[OtpCopyActivity]）：用户点这一下本身就是前台手势，
     * 页面起来后进程有前台身份，写入才能过 ColorOS 的 AppOps 门；用 Service/广播在后台写不进去。
     */
    fun action(ctx: Context, code: String, notifId: String): Notification.Action {
        val pi = PendingIntent.getActivity(
            ctx,
            // 请求码由通知 id 稳定派生：同一条通知更新时复用同一个 PendingIntent，
            // FLAG_UPDATE_CURRENT 会把新的验证码写进 extras，不会留下一堆旧码 PendingIntent
            notifId.hashCode(),
            pageIntent(ctx, code, notifId, userTap = true),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Action.Builder(
            Icon.createWithResource(ctx, R.drawable.ic_content_copy),
            ACTION_TITLE_PREFIX + code,
            pi,
        ).build()
    }

    /**
     * 镜像通知落定后调用：开了「验证码自动写入剪贴板」就尝试直接写。
     *
     * 直接写确认成功即收口（按开关决定是否撤通知）；未确认就拉起透明页补写；
     * 透明页也被拦下则降级为可点击的提示通知，避免「识别到了但什么也没发生」。
     *
     * @param ts 该帧通知时间戳（参与去重键：新消息同码也要重新复制，同帧重发才跳过）
     */
    fun autoCopyIfEnabled(ctx: Context, code: String, notifId: String, ts: Long) {
        if (!isAvailable(ctx)) return
        if (!OtpModule.autoCopyEnabled(ctx)) return

        val key = "$notifId|$ts|$code"
        if (key == lastAutoKey) return
        lastAutoKey = key

        val app = ctx.applicationContext ?: ctx
        val sensitive = OtpModule.sensitiveClipEnabled(app)
        when (ClipSync.writeObserved(app, code, sensitive = sensitive)) {
            ClipSync.WriteResult.VERIFIED -> {
                LinkHub.log("← 镜像通知验证码已自动写入剪贴板（${code.length} 位）")
                afterCopied(app, notifId)
            }

            ClipSync.WriteResult.UNVERIFIED -> {
                LinkHub.log("← 镜像通知验证码后台写入未确认，尝试透明页补写（${code.length} 位）")
                launchPage(app, code, notifId)
            }

            ClipSync.WriteResult.UNAVAILABLE -> {
                LinkHub.log("← 镜像通知验证码未写入：本机剪贴板服务不可用")
            }
        }
    }

    /** 透明页在前台身份下的写入：直接复用剪贴板同步的回读校验；敏感标记按模块设置决定。 */
    internal fun writeInForeground(ctx: Context, code: String): ClipSync.WriteResult =
        ClipSync.writeAndVerify(ctx, code, sensitive = OtpModule.sensitiveClipEnabled(ctx))

    /**
     * 透明页跑完后的收口（成功/失败、手动点按钮/后台自动）。
     *
     * 成功时：撤掉兜底提示通知，并按「复制成功后撤掉镜像通知」开关决定要不要立即撤掉那条镜像通知；
     * 失败时：手动点按钮由透明页 Toast 告知；后台自动补写失败则降级为可点击的提示通知。
     */
    fun onPageFinished(
        ctx: Context,
        code: String,
        notifId: String,
        ok: Boolean,
        userTap: Boolean,
    ) {
        clearWatchdog()
        pendingAuto = null
        val app = ctx.applicationContext ?: ctx
        if (!ok) {
            LinkHub.log(
                if (userTap) {
                    "← 用户点击复制验证码未写入（${code.length} 位）"
                } else {
                    "← 镜像通知验证码透明页补写未确认（${code.length} 位），降级为点击复制提示"
                }
            )
            if (!userTap) showFallbackNotice(app, code, notifId)
            return
        }
        LinkHub.log(
            if (userTap) {
                "← 已复制验证码（${code.length} 位，回读一致）"
            } else {
                "← 透明页补写验证码成功（${code.length} 位，回读一致）"
            }
        )
        afterCopied(app, notifId)
    }

    /** 复制成功后的统一收口：清掉兜底提示，按开关撤掉镜像通知（历史消息不受影响）。 */
    private fun afterCopied(app: Context, notifId: String) {
        cancelFallbackNotice(app)
        if (!OtpModule.dismissAfterCopyEnabled(app)) return
        NotifRenderer.dismissNow(app, notifId)
        LinkHub.log("验证码复制成功：已按设置撤掉镜像通知")
    }

    /** 镜像通知被撤掉（对端删除 / 复制后撤掉）时调用：由 [NotifRenderer.dismissNow] 转发。 */
    fun onMirrorRemoved(ctx: Context, notifId: String) {
        if (noticeNotifId == notifId) cancelFallbackNotice(ctx.applicationContext ?: ctx)
    }

    /**
     * 拉起透明页补写，并挂超时看门狗。
     *
     * 常见失败：ColorOS 未授权「显示在其他应用上层」时，后台写剪贴板被 AppOps 拦掉（op=30
     * result=false），后台拉起透明页又被 BAL 拦掉且不抛异常；因此看门狗到点必须降级为
     * 可点击的提示通知，不能只写一行日志让用户以为「压根没识别」。
     */
    private fun launchPage(app: Context, code: String, notifId: String) {
        clearWatchdog()
        val req = PageReq(code, notifId)
        pendingAuto = req
        val wd = Runnable {
            watchdog = null
            pendingAuto = null
            LinkHub.log("镜像通知验证码透明页补写超时（可能被后台启动限制拦下），降级为点击复制提示")
            showFallbackNotice(app, req.code, req.notifId)
        }
        watchdog = wd
        main.postDelayed(wd, LAUNCH_TIMEOUT_MS)

        val started = runCatching { app.startActivity(pageIntent(app, code, notifId, userTap = false)) }
        if (started.isFailure) {
            clearWatchdog()
            pendingAuto = null
            val why = started.exceptionOrNull()?.javaClass?.simpleName ?: "未知异常"
            LinkHub.log("镜像通知验证码透明页拉起失败（$why），降级为点击复制提示")
            showFallbackNotice(app, code, notifId)
        }
    }

    private fun clearWatchdog() {
        watchdog?.let { main.removeCallbacks(it) }
        watchdog = null
    }

    // ------------------------------------------------------------ 兜底提示通知

    /**
     * 兜底提示：后台自动复制没能完成时，用一条带验证码标题的通知让用户一眼看到
     * 「识别到了」，点一下（用户手势）再走透明页写入，不再要求用户先展开镜像通知找按钮。
     *
     * 渠道用 IMPORTANCE_HIGH 但静音不震动：镜像通知本身已经响过/震过，这里只做可见提示，
     * 不二次打扰；锁屏上按 VISIBILITY_PRIVATE 隐藏内容。
     */
    private fun showFallbackNotice(ctx: Context, code: String, notifId: String) {
        ensureNoticeChannel(ctx)
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val pi = PendingIntent.getActivity(
            ctx,
            NOTICE_REQUEST_CODE,
            pageIntent(ctx, code, notifId, userTap = true),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(ctx, CH_ID_NOTICE)
            .setSmallIcon(R.drawable.ic_content_copy)
            .setContentTitle("已识别验证码：$code")
            .setContentText("点此复制到剪贴板")
            .setStyle(NotificationCompat.BigTextStyle().bigText("已识别验证码：$code\n点此复制到剪贴板"))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(pi)
            .addAction(0, ACTION_TITLE_PREFIX + code, pi)
        // 顺手给出让「后台自动复制」真正生效的权限入口（与剪贴板同步的引导口径一致）
        if (!OverlayAccess.isGranted(ctx)) {
            builder.addAction(0, "开启后台自动复制", OverlayAccess.settingsPendingIntent(ctx))
        } else if (OverlayAccess.isMiuiFamily()) {
            builder.addAction(0, "允许后台弹出界面", OverlayAccess.backgroundStartPendingIntent(ctx))
        }
        runCatching { nm.notify(NOTIF_ID_NOTICE, builder.build()) }
            .onFailure { LinkHub.log("验证码提示通知发送失败（可能未授予通知权限）：${it.message}") }
        noticeNotifId = notifId
        LinkHub.log("已识别验证码并弹出点击复制提示（${code.length} 位）")
    }

    private fun cancelFallbackNotice(ctx: Context) {
        noticeNotifId = null
        runCatching {
            ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID_NOTICE)
        }
    }

    private fun ensureNoticeChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CH_ID_NOTICE) != null) return
        val ch = NotificationChannel(
            CH_ID_NOTICE,
            "验证码快捷复制",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "后台无法自动写入剪贴板时提示已识别的验证码，点一下即可复制"
            // 镜像通知本身已经响过/震过，这里只做可见提示，不二次打扰
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PRIVATE
        }
        nm.createNotificationChannel(ch)
    }

    /** 透明页 / 兜底提示通知共用的落点 Intent：独立任务、无动画、不进最近任务。 */
    private fun pageIntent(ctx: Context, code: String, notifId: String, userTap: Boolean): Intent =
        Intent(ctx, OtpCopyActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION or
                    Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
            )
            putExtra(OtpCopyActivity.EXTRA_CODE, code)
            putExtra(OtpCopyActivity.EXTRA_NOTIF_ID, notifId)
            putExtra(OtpCopyActivity.EXTRA_USER_TAP, userTap)
        }
}
