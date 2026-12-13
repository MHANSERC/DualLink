package com.duallink.app.module.builtin

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import com.duallink.app.notif.NotifHaptics
import com.duallink.proto.JsonFlat

/**
 * 低电量提醒帧的线上格式（`/m/builtin_battery/alert`）。
 *
 * 为什么不直接复用 [BatterySnapshot]：两者语义不同。
 * `state` 是「我现在多少电」的周期性快照，谁都能发、不表达态度；
 * `alert` 是「我已经跌破了我自定的阈值」的一次性事件，
 * 带上 [threshold] 才能在接收端说清「为什么这条值得打扰你」。
 *
 * [charging] 只用来把通知文案说准（充电中掉到 15% 和待机掉到 15% 是两回事），
 * 不参与「该不该响」的判定——该不该响是接收端的事。
 */
data class LowBatteryAlert(
    val level: Int,
    val threshold: Int,
    val charging: Boolean,
    val ts: Long,
)

/**
 * 低电量提醒在**接收端**的呈现方式。
 *
 * 分工原则：发不发提醒由发送端的电量与阈值决定（它才知道自己快没电了），
 * 要不要响、以什么方式响由接收端本机设置决定（只有机主知道自己现在能不能被打扰）。
 * 于是同一帧到两台手机，可以一台弹通知、另一台只震动，互不影响。
 */
object BatteryAlert {

    /** 独立渠道：低电量提醒和「镜像通知」是两件事，用户应该能在系统设置里单独关掉一个。 */
    const val CHANNEL_ID: String = "duallink_battery_alert"

    /** 渠道名与描述走中文，系统设置页里用户看到的就是这句。 */
    private const val CHANNEL_NAME = "对端低电量提醒"

    private const val CHANNEL_DESC = "另一台手机电量跌破你设置的阈值时提醒你"

    /** 固定 tag/id：同一件事只留一条通知，第二次提醒覆盖第一条，不在通知栏堆成一片。 */
    private const val NOTIF_TAG = "duallink:battery_alert"
    private const val NOTIF_ID = 0x8A17

    /**
     * 震动时长。比镜像通知的 400ms 略长一点：
     * 低电量是「需要你去充电」的事，值得比「来了一条通知」更明显。
     */
    private const val VIBRATE_MS = 500L

    // ---------------------------------------------------------------- 编解码

    fun encode(a: LowBatteryAlert): ByteArray = JsonFlat.encode(
        mapOf(
            "level" to a.level,
            "threshold" to a.threshold,
            "charging" to a.charging,
            "ts" to a.ts,
        )
    ).toByteArray(Charsets.UTF_8)

    /**
     * 解析提醒帧。[level] 与 [threshold] 缺失即视为非法帧返回 null——
     * 缺了这两项，通知文案只能说「对端电量低」，说不清低到什么程度，不如不响。
     */
    fun decode(text: String, now: Long): LowBatteryAlert? {
        val map = runCatching { JsonFlat.decode(text) }.getOrNull() ?: return null
        val level = (map["level"] as? Number)?.toInt() ?: return null
        val threshold = (map["threshold"] as? Number)?.toInt() ?: return null
        val charging = map["charging"] as? Boolean ?: false
        val ts = (map["ts"] as? Number)?.toLong() ?: now
        return LowBatteryAlert(
            level = level.coerceIn(0, 100),
            threshold = threshold.coerceIn(0, 100),
            charging = charging,
            ts = ts,
        )
    }

    // ---------------------------------------------------------------- 本机呈现

    /**
     * 按本机设置呈现一次提醒，返回一句给日志看的结果。
     *
     * 两项设置都关闭时什么都不做，但**照样返回结论**：
     * 日志里出现「两项都关闭」比什么都没有更有用——那说明链路是通的，只是机主不想被打扰。
     */
    fun present(
        ctx: Context?,
        alert: LowBatteryAlert,
        notifyEnabled: Boolean,
        vibrateEnabled: Boolean,
    ): String {
        // 宿主上下文可能是 null（模块被停用/宿主未附着），此时只留结论，不去碰系统服务
        val context = ctx ?: return "宿主上下文缺失，未呈现"
        if (!notifyEnabled && !vibrateEnabled) return "本机通知与震动都已关闭，仅记录"

        val done = mutableListOf<String>()
        if (notifyEnabled) {
            done += if (postNotification(context, alert)) "系统通知" else "系统通知（通知权限未授予，已跳过）"
        }
        if (vibrateEnabled) {
            // 复用镜像通知那套触感：它已经把 usage 标成 NOTIFICATION，
            // 避开了「系统触感反馈关闭时震动被吞」的坑（M0 #7 实测过）。
            NotifHaptics.vibrateOnce(context, VIBRATE_MS)
            done += "震动"
        }
        return done.joinToString(" + ")
    }

    /** 系统通知是否可能真的弹出来（Android 13+ 需要运行时授权）。 */
    fun canPost(ctx: Context?): Boolean {
        val context = ctx ?: return false
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun postNotification(ctx: Context, alert: LowBatteryAlert): Boolean {
        if (!canPost(ctx)) return false
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return false

        ensureChannel(ctx)
        val suffix = if (alert.charging) "（对端正在充电）" else ""
        val n = Notification.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentTitle("对端手机电量低")
            .setContentText("对端电量 ${alert.level}%，低于你设置的 ${alert.threshold}% 阈值$suffix")
            .setStyle(
                Notification.BigTextStyle()
                    .bigText("对端电量 ${alert.level}%，低于你设置的 ${alert.threshold}% 阈值。$suffix\n可以在「模块 → 电量看板」里改阈值或关掉这项提醒。")
            )
            .setCategory(Notification.CATEGORY_REMINDER)
            .setWhen(if (alert.ts > 0) alert.ts else System.currentTimeMillis())
            .setShowWhen(true)
            .setAutoCancel(true)
            .build()

        return runCatching {
            nm.notify(NOTIF_TAG, NOTIF_ID, n)
            true
        }.getOrDefault(false)
    }

    /**
     * 建渠道。minSdk 是 26，渠道 API 一定在，不用再判断版本。
     *
     * 渠道属性不设修订号重建机制：这里没有「必须覆盖用户已改设置」的需求，
     * 用户手动调过的渠道策略应该被尊重。
     */
    private fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val ch = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = CHANNEL_DESC
            // 渠道不震：震动由本机开关显式触发，免得「关了震动还震」
            enableVibration(false)
        }
        nm.createNotificationChannel(ch)
    }
}
