package com.duallink.app.clip

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat
import com.duallink.app.link.LinkHub
import com.duallink.app.link.LinkService

/**
 * 剪贴板模块设置改动后，把「界面上看得见的状态」刷新一遍。
 *
 * 为什么需要这一层：磁贴与常驻通知都是系统侧持有的 UI，
 * 改完设置项它们不会自己重画——用户会看到「开关关了、磁贴还亮着」这种自相矛盾的状态，
 * 误以为是开关没生效。所以改完设置主动戳一下这两处。
 *
 * 只做刷新，不改任何功能状态；剪贴板读取本身不在这里触发。
 */
object ClipEntrances {

    /**
     * 「发送剪贴板」的落点 Intent —— 磁贴与常驻通知按钮共用这一份，避免两处 flag 走偏。
     *
     * NEW_TASK：磁贴 / 通知的执行上下文都不是 Activity，不加会直接抛异常；
     * 配合 Manifest 里给透明页单独设的 taskAffinity，它独占一个任务，不会和 MainActivity 混在一起。
     * NO_ANIMATION：一次「点一下就完」的动作不该有一次任务切换动画，否则观感是闪一下。
     * EXCLUDE_FROM_RECENTS：这个任务不该出现在最近任务里（Manifest 已声明，这里双保险兜住个别 ROM）。
     */
    fun grabIntent(ctx: Context): Intent = Intent(ctx, ClipGrabActivity::class.java).apply {
        addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_NO_ANIMATION or
                Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
        )
    }

    /**
     * 通知按钮用的 PendingIntent 版本（Android 14 起磁贴也只认这个）。
     *
     * requestCode 由调用方给：两个入口用不同的码，避免 PendingIntent 按「同 component + 同 requestCode」
     * 被判为同一个对象而互相覆盖。
     */
    fun grabPendingIntent(ctx: Context, requestCode: Int): PendingIntent = PendingIntent.getActivity(
        ctx,
        requestCode,
        grabIntent(ctx),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * 「写入本机剪贴板」透明页的落点 Intent。
     *
     * 为什么也走 Activity：ColorOS 等 ROM 对 `OP_WRITE_CLIPBOARD` 加了前台门，
     * 后台服务写入会被静默拦截；透明页一起，进程就有前台窗口，写入才能过门并由回读校验确认。
     * FLAG_NOT_TOUCHABLE + 透明主题在 Activity 内设置，这里只管「别串任务、别留动画、别进最近任务」。
     */
    fun applyIntent(ctx: Context, userTap: Boolean): Intent =
        Intent(ctx, ClipApplyActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION or
                    Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
            )
            // 用户点通知进来的要回一句 Toast；后台自动兜底进来的保持静默，不能打扰用户
            putExtra(ClipApplyActivity.EXTRA_USER_TAP, userTap)
        }

    /** 通知按钮用的 PendingIntent 版本：一次点击即一次前台手势，写入才可能放行。 */
    fun applyPendingIntent(ctx: Context, requestCode: Int): PendingIntent = PendingIntent.getActivity(
        ctx,
        requestCode,
        applyIntent(ctx, userTap = true),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun refreshAll(ctx: Context) {
        // 磁贴：requestListeningState 会让系统回调 onStartListening → refresh()，state/subtitle 才会跟上；
        // 用户没把这个磁贴拖到面板上时系统会静默忽略，不需要额外判断
        runCatching {
            TileService.requestListeningState(ctx, ComponentName(ctx, ClipTileService::class.java))
        }

        // 常驻通知：重发一次，让「发送剪贴板」按钮的显隐立即生效。
        // 服务没起（session 为空）就没什么可刷的——硬拉起来会平白多出一条前台通知
        if (LinkHub.session == null) return
        runCatching {
            ContextCompat.startForegroundService(
                ctx,
                Intent(ctx, LinkService::class.java).setAction(LinkService.ACTION_REFRESH_NOTIF),
            )
        }
    }
}
