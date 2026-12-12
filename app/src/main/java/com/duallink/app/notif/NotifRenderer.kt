package com.duallink.app.notif

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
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
        val big = if (p.big.isNotBlank()) p.big else p.text

        val n = Notification.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_chat)
            .setContentTitle(title)
            .setContentText(p.text)
            .setSubText("来自 ${p.app}")
            .setStyle(Notification.BigTextStyle().bigText(big))
            .setWhen(if (p.ts > 0) p.ts else System.currentTimeMillis())
            .setShowWhen(true)
            .setAutoCancel(true)
            .build()

        nm.notify(TAG_PREFIX + p.id, idFor(p.id), n)

        // 渠道震动在部分 ROM 上会被系统策略拦掉（M0 #7 实测：ColorOS 移植包不震动），
        // 这里再主动震一次，保证「另一台手机来通知」一定有感。
        // 震动做成可关闭（本机意愿），关掉后只发通知不震。
        if (ctx.notifHaptic) {
            NotifHaptics.vibrateOnce(ctx)
        }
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
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.cancel(TAG_PREFIX + notifId, idFor(notifId))
    }

    /** 用 id 的稳定哈希做通知 id，保证同一条通知始终落到同一个槽位。 */
    private fun idFor(notifId: String): Int {
        val h = notifId.hashCode() and 0x7FFFFFFF
        return 1000 + (h % 100000)
    }
}
