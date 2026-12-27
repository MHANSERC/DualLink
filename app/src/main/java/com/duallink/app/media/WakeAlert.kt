package com.duallink.app.media

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationCompat

/**
 * 熄屏 / 锁屏时唤醒对端音乐软件的「全屏通知」（2026-12-27）。
 *
 * ## 为什么需要它
 *
 * 普通 `startActivity` 在熄屏时就算被 ROM 放行（HyperOS 要「后台弹出界面」+「锁屏显示」），
 * 也只是把任务切到锁屏后面，屏幕不会亮（实测 `mWakefulness=Dozing`，用户什么都看不到）。
 * 全屏通知（Full-screen intent）是闹钟 / 来电走的正规通道：系统收到 high importance 通知后
 * 自动亮屏并在锁屏上层拉起它携带的 PendingIntent。
 *
 * ## 权限
 *
 * Android 14+ 起 `USE_FULL_SCREEN_INTENT` 是特殊应用权限，非通话 / 闹钟类应用默认不授予，
 * 需用户到「全屏通知」设置页手动允许。这里提供检测（[canUseFullScreen]）与跳转（[settingsIntent]），
 * 没授权时调用方应回失败回执而不是假装成功。
 */
object WakeAlert {

    /**
     * 全屏通知专用渠道（高重要性）。
     *
     * 为什么不设无声：ColorOS 17 实测把「无声的高重要性渠道」按 importance=3(DEFAULT) 处理，
     * 全屏通知不触发（`OplusNotificationTrackHelper: PostNotification … importance=3`）；
     * 保留默认提示音才会维持 importance=4(HIGH) 并正常亮屏弹出。
     * 渠道 id 带 v2：渠道声音/重要性创建后不可改，只能换新 id。
     */
    private const val CH_ID = "wake_screen_fsi_v2"

    /** 固定通知 id：同一时间只会有一个「正在唤醒」通知。 */
    private const val NOTIF_ID = 0x57414B45 // 'WAKE'

    /** 通知停留时长（毫秒）：全屏通知触发后再留一点给用户看到，之后自动消失。 */
    private const val NOTIF_TIMEOUT_MS = 8000L

    /** 亮屏唤醒锁持有时长（毫秒）：只要触发一次 wakeUp 即可，随后释放，避免常亮耗电。 */
    private const val WAKELOCK_MS = 4000L

    /** 是否可以使用全屏通知：Android 14+ 看特殊权限，低版本恒 true。 */
    fun canUseFullScreen(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return true
        return runCatching {
            ctx.getSystemService(NotificationManager::class.java)?.canUseFullScreenIntent() ?: false
        }.getOrDefault(false)
    }

    /** 「全屏通知」权限设置页；ROM 解析不到退回应用详情页，不让用户点了没反应。 */
    fun settingsIntent(ctx: Context): Intent {
        val page = Intent(
            Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
            Uri.parse("package:${ctx.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val resolvable = runCatching { ctx.packageManager.resolveActivity(page, 0) }.getOrNull() != null
        if (resolvable) return page
        return Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${ctx.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CH_ID) != null) return
        val ch = NotificationChannel(CH_ID, "熄屏唤醒", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "熄屏或锁屏时唤醒对端音乐软件的全屏通知"
            setShowBadge(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(ch)
    }

    /**
     * 发全屏通知：系统亮屏并把 [target] 的 Activity 拉到锁屏上层。
     *
     * @param target 目标应用的 LAUNCHER 意图（见 [MediaWake.launchIntent]）
     * @param appLabel 通知文案里显示的应用名
     * @return false = 没发出去（缺全屏通知权限 / 通知被禁 / 系统拒绝），调用方应回失败回执
     */
    fun launch(ctx: Context, target: Intent, appLabel: String): Boolean {
        if (!canUseFullScreen(ctx)) return false
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return false
        ensureChannel(ctx)
        val pi = PendingIntent.getActivity(
            ctx,
            0,
            target,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(ctx, CH_ID)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("正在唤醒「$appLabel」")
            .setContentText("熄屏唤醒 · 点按打开")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setFullScreenIntent(pi, true)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setTimeoutAfter(NOTIF_TIMEOUT_MS)
            .build()
        return runCatching { nm.notify(NOTIF_ID, n); true }.getOrDefault(false)
    }

    /**
     * 熄屏时请求亮屏：拿一把带 ACQUIRE_CAUSES_WAKEUP 的 FULL_WAKE_LOCK 亮屏（4 秒后自动释放）。
     *
     * 为什么需要它：全屏通知并非所有 ROM 都会照做——ColorOS 17 实测通知已发、`USE_FULL_SCREEN_INTENT`
     * 也已 allow，系统仍不触发亮屏（通知唯一 importance 被记成 3）。这把旧式唤醒锁在 AOSP
     * PowerManagerService 里仍被支持（ACQUIRE_CAUSES_WAKEUP 会直接 wakeUp），需要普通权限 WAKE_LOCK。
     * 部分新 ROM 上可能不生效，所以调用方同时保留 FSI，两条腿走路。
     *
     * @return 是否成功请求（拿到锁只是尽力而为，不代表屏幕一定亮）
     */
    fun wakeUpScreen(ctx: Context): Boolean {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return runCatching {
            @Suppress("DEPRECATION")
            pm.newWakeLock(
                PowerManager.FULL_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE,
                "DualLink:wake",
            ).apply {
                setReferenceCounted(false)
                acquire(WAKELOCK_MS)
            }
            true
        }.getOrDefault(false)
    }

    /** 撤掉「正在唤醒」全屏通知（避免通知栏残留）。 */
    fun cancel(ctx: Context) {
        runCatching { ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID) }
    }
}
