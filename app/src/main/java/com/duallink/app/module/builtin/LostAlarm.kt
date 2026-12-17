package com.duallink.app.module.builtin

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.duallink.app.notif.NotifHaptics

/**
 * 防丢报警的**本机呈现层**（#20）。
 *
 * 为什么单独一个类而不是塞进 [LostModule]：
 * 「什么时候该报警」是业务判定（冷静期、主动断开、蓝牙状态），
 * 「报警长什么样」是系统资源操作（通知渠道 / 音频 / 震动器）。
 * 两者的失败模式完全不同——前者错是误报骚扰，后者错是静默失败——分开写才查得清。
 *
 * 呈现三件套与 [BatteryAlert] 保持同一套约定：
 * 固定 tag/id（同一件事只留一条通知）、渠道自带关闭开关（系统设置里能单独关掉）、
 * 震动不挂渠道而由 App 主动触发（渠道震动实测会被厂商策略吞掉，见 M0 #7）。
 */
object LostAlarm {

    private const val TAG = "DualLink-Lost"

    /**
     * 独立渠道：防丢报警和通知镜像、低电量提醒是三件不同的事，必须能在系统里分开关。
     *
     * ID 里带版本号，而不是「同 ID 删了重建」：Android 会记住被删渠道的打扰属性，
     * 同一 ID 重新创建时把 sound=null、vibration=false 原样搬回来。22:47 真机实测证实了这点——
     * prefs 里的修订号已经写到 2（说明 delete+create 确实跑过），渠道却仍是静默配置，
     * 通知照旧只落通知栏、不弹横幅。所以想改渠道的打扰属性，只能换一个全新 ID。
     */
    const val CHANNEL_ID: String = "duallink_lost_alert_v2"

    /** 上一代报警渠道：属性被系统记住、改不动，只能删掉换新 ID，免得系统设置页里留个删不掉的死渠道。 */
    private const val LEGACY_CHANNEL_ID: String = "duallink_lost_alert"

    private const val CHANNEL_NAME = "防丢报警"

    private const val CHANNEL_DESC = "与另一台设备的连接意外断开且没有自动重连时报警"

    /** 渠道级振动节奏，与 present 的默认节奏同形；渠道震动被厂商策略吞掉时仍由 NotifHaptics 兜底。 */
    private val CHANNEL_VIBRATION = longArrayOf(0L, 700L, 250L, 700L, 250L, 700L)

    /** 固定 tag/id：报警是「一件事」，重复报警只更新这一条，不在通知栏堆成一片。 */
    private const val NOTIF_TAG = "duallink:lost_alert"
    private const val NOTIF_ID = 0x1057

    /**
     * 单次报警音时长。
     *
     * 不无限响：无限响在真丢了手机时同样救不回来，但一定会让人在找回手机后第一时间卸载 App。
     * 6 秒足够从隔壁房间听见，配合「重复报警」已经把「持续提醒」的效果覆盖掉了。
     */
    const val SOUND_MS: Long = 6_000L

    /** 报警音与震动都走主线程 Handler：系统通知与 Ringtone 也都要求主线程上下文。 */
    private val timer = Handler(Looper.getMainLooper())

    /** 当前正在播的报警音；null 表示没在响。 */
    private var ringtone: Ringtone? = null

    /** 到点停声的回调，提前停止时要能撤掉。 */
    private var stopSound: Runnable? = null

    // ---------------------------------------------------------------- 呈现

    /**
     * 报警一次，返回一句给日志看的结果。
     *
     * 与低电量提醒同样的口径：三项都关时照样返回结论，
     * 日志里出现「全关」比什么都不写更有用——那说明链路判定是通的，只是机主不想被打扰。
     */
    fun present(
        ctx: Context?,
        peerName: String,
        graceSeconds: Int,
        round: Int,
        total: Int,
        notifyEnabled: Boolean,
        soundEnabled: Boolean,
        vibrateEnabled: Boolean,
        ringSeconds: Int = (SOUND_MS / 1000L).toInt(),
        vibrateTimings: LongArray = longArrayOf(0L, 700L, 250L, 700L, 250L, 700L),
    ): String {
        val context = ctx ?: return "宿主上下文缺失，未报警"
        val done = mutableListOf<String>()
        if (notifyEnabled) {
            val ok = postNotification(context, peerName, graceSeconds, round, total)
            done += if (ok) "系统通知" else "系统通知（通知权限未授予，已跳过）"
        }
        if (soundEnabled) {
            done += if (playAlarmSound(context, ringSeconds)) "报警音 ${ringSeconds} 秒" else "报警音（没取到系统铃声，已跳过）"
        }
        if (vibrateEnabled) {
            // 节奏由模块按「震感档位」给：开会时的轻震和厚包里的强震不该用同一套时间表。
            NotifHaptics.vibratePattern(context, vibrateTimings)
            done += "震动（${vibrateTimings.size / 2} 段）"
        }
        return if (done.isEmpty()) "通知、声音、震动都已关闭，仅记录" else done.joinToString(" + ")
    }

    /**
     * 立刻静音并撤掉通知。
     *
     * 三个调用场景：链路重连成功、用户停用模块、用户关掉模块总开关。
     * 任何一个场景残留一条「还在响」的报警都是最糟的体验，所以这个方法必须幂等且不抛异常。
     */
    fun silence(ctx: Context?) {
        stopSoundNow()
        val context = ctx ?: return
        runCatching {
            context.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_TAG, NOTIF_ID)
        }
    }

    /** 通知是否可能真的弹出来（Android 13+ 需要运行时授权）。自检也用它报结论。 */
    fun canPost(ctx: Context?): Boolean {
        val context = ctx ?: return false
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    // ---------------------------------------------------------------- 音频

    /**
     * 播一次报警音。
     *
     * 走 `USAGE_ALARM` 而不是通知音：报警该走闹钟音量通道，
     * 否则用户把「通知音量」调到 0（很多人常年静音通知）时，报警就成了哑巴。
     * 代价是勿扰模式下仍可能被拦，这一点写进了模块说明页，不假装能绕过。
     */
    private fun playAlarmSound(ctx: Context, seconds: Int): Boolean {
        stopSoundNow()
        val uri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            ?: return false
        val rt = runCatching { RingtoneManager.getRingtone(ctx, uri) }.getOrNull() ?: return false
        runCatching {
            rt.audioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        }
        val played = runCatching {
            rt.play()
            true
        }.getOrDefault(false)
        if (!played) {
            Log.w(TAG, "alarm ringtone play failed")
            return false
        }
        ringtone = rt
        val stop = Runnable { stopSoundNow() }
        stopSound = stop
        // 时长来自模块设置（3/6/10 秒），不再写死：房间大小和忍受度因人而异。
        timer.postDelayed(stop, seconds.coerceIn(1, 30) * 1000L)
        return true
    }

    private fun stopSoundNow() {
        stopSound?.let { timer.removeCallbacks(it) }
        stopSound = null
        val rt = ringtone ?: return
        ringtone = null
        runCatching {
            if (rt.isPlaying) rt.stop()
        }.onFailure { Log.w(TAG, "stop alarm sound failed: ${it.message}") }
    }

    // ---------------------------------------------------------------- 通知

    private fun postNotification(
        ctx: Context,
        peerName: String,
        graceSeconds: Int,
        round: Int,
        total: Int,
    ): Boolean {
        if (!canPost(ctx)) return false
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return false
        ensureChannel(ctx)

        val who = peerName.ifBlank { "另一台设备" }
        val title = if (total > 1) "可能丢手机了（第 $round/$total 次提醒）" else "可能丢手机了"
        val line = "与「$who」的连接已断开超过 $graceSeconds 秒且没有自动重连。" +
            " 手机可能落在刚才的位置，也可能对端已经关机/走远。"
        val n = Notification.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle(title)
            .setContentText(line)
            .setStyle(
                Notification.BigTextStyle()
                    .bigText(
                        "$line\n\n" +
                            "说明：蓝牙连接态拿不到 RSSI，本机只能用「断连」判断你可能走远了；" +
                            "重连成功或在「模块 → 防丢报警」里关掉开关，报警会立刻停止。"
                    )
            )
            .setCategory(Notification.CATEGORY_ALARM)
            .setWhen(System.currentTimeMillis())
            .setShowWhen(true)
            .setAutoCancel(true)
            .build()

        return runCatching {
            nm.notify(NOTIF_TAG, NOTIF_ID, n)
            true
        }.getOrDefault(false)
    }

    /**
     * 建渠道。minSdk 26，渠道 API 一定在，不用判版本。
     *
     * 渠道自身是「有声 + 震动 + 锁屏公开」，因为顶部横幅的资格由渠道决定：
     * 系统把静默渠道判为「不打扰」，importance 给到 4 也照样只落通知栏、不弹横幅。
     * 属性改不动的原因和换 ID 的理由见 CHANNEL_ID 的注释，这里不再做「同 ID 删除重建」。
     *
     * 注意：代码侧到此为止。渠道有声 + 高重要级已让通知在 dumpsys 里成为 interruptive，
     * 剩下那一步在系统层——MIUI 的「悬浮通知」默认是关的，用户去
     * 设置 → 应用 → DualLink → 通知 → 防丢报警 → 打开「悬浮通知」（以及「锁屏通知」显示内容），
     * 横幅/锁屏弹窗才会出现。这不是 App 能替用户打开的开关，不用再改代码，
     * 也别为它另做一套悬浮窗自绘。
     *
     * 这不替代原有报警音——playAlarmSound 走 USAGE_ALARM 独立播放，
     * NotifHaptics 也不经渠道，两者逻辑保持不变。
     */
    private fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        // 上一代静默渠道：属性改不动又不会再被用到，删掉，别在系统设置页里留个删不干净的死渠道。
        runCatching { nm.deleteNotificationChannel(LEGACY_CHANNEL_ID) }
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val ch = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = CHANNEL_DESC
            // 默认通知音：取不到就留空，让系统按渠道默认值处理，绝不写 null 把渠道锁成静默。
            channelSound()?.let {
                // 渠道音走 USAGE_NOTIFICATION：这是「有人找你」的提示音，与报警音走的 USAGE_ALARM 分开。
                setSound(
                    it,
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
            }
            enableVibration(true)
            vibrationPattern = CHANNEL_VIBRATION
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(ch)
        Log.i(TAG, "lost channel created: $CHANNEL_ID")
    }

    /** 系统默认通知音；只有取不到时才返回 null。 */
    private fun channelSound(): Uri? =
        RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
}
