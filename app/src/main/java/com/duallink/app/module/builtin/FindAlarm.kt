package com.duallink.app.module.builtin

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import com.duallink.app.module.ModuleRegistry
import com.duallink.app.notif.NotifHaptics
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 找手机（#18）的**本机呈现层**：响铃 + 震动 + 通知。
 *
 * 与 [LostModule] 的报警分开写：防丢是「断连后响几轮」，找手机是「对端发起后一直响到
 * 停止或超时」，生命周期、停止入口、通知文案都不同；但音频都走 `USAGE_ALARM` 通道，
 * 道理一样——很多人常年把通知/铃声音量关着，只有闹钟通道还能把人叫过来。
 *
 * ## 静音状态强响做到哪一步
 *
 * 1. 铃声用 `AudioAttributes.USAGE_ALARM`：静音模式（ringer 静默）不影响闹钟流；
 * 2. 若闹钟音量低于最大，临时调到最大（setStreamVolume 被 ROM 后台拦时改走
 *    `adjustStreamVolume` 闭环步进，必要时带 FLAG_SHOW_UI），停止后恢复原档位；
 * 3. 同时循环震动（[NotifHaptics] 的 USAGE_ALARM 波形，repeat=0 持续循环）。
 *
 * 边界：勿扰模式若把「闹钟」也设为静音，本应用没有通知策略访问权限，无法强制穿透，
 * 这一点不假装能绕过（写进模块说明页）。
 */
object FindAlarm {

    private const val TAG = "DualLink-Find"

    /** 独立渠道：和通知镜像、防丢报警、低电量提醒都能在系统通知设置里单独开关。 */
    const val CHANNEL_ID: String = "duallink_find_ring_v1"

    private const val CHANNEL_NAME = "找手机响铃"

    private const val CHANNEL_DESC = "对端发起「找手机」时在本机响铃并震动"

    /** 固定 tag/id：一次找手机只占一条通知，重复响铃只更新这一条。 */
    private const val NOTIF_TAG = "duallink:find_ring"

    private const val NOTIF_ID = 0x18F1

    /** 通知栏「停止响铃」按钮的广播 action（显式广播，只发给本应用的 [FindStopReceiver]）。 */
    const val ACTION_STOP: String = "com.duallink.app.action.FIND_STOP"

    /** 响铃期间循环震动节奏：0 延迟 → 震 0.8s → 停 0.4s × 3 段 → 静默 0.8s 后从头循环。 */
    private val VIBRATE_PATTERN = longArrayOf(0L, 800L, 400L, 800L, 400L, 800L, 800L)

    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var ringtone: Ringtone? = null

    @Volatile
    private var stopRunnable: Runnable? = null

    @Volatile
    private var loopRunnable: Runnable? = null

    @Volatile
    private var savedAlarmVolume: Int = -1

    @Volatile
    private var appCtx: Context? = null

    private val _ringing = MutableStateFlow(false)

    /** 本机当前是否正在响铃（被对端找手机触发）。UI 用它显示「停止本机响铃」按钮。 */
    val ringing: StateFlow<Boolean> = _ringing

    // ---------------------------------------------------------------- 开始 / 停止

    /**
     * 开始响铃，返回一句给日志看的呈现结论。
     *
     * 幂等且可重入：已经在响时再次收到 `/find/ring`（对端连点）会先按旧状态收尾，
     * 再按新参数重新计时，不会叠两路声音。
     */
    @Synchronized
    fun start(ctx: Context, seconds: Int, vibrate: Boolean, forceVolume: Boolean): String {
        val app = ctx.applicationContext
        if (_ringing.value) stopInternal("再次收到响铃指令，按新请求重新计时")
        val dur = seconds.coerceIn(5, 300)
        val done = mutableListOf<String>()

        if (forceVolume) {
            val saved = raiseAlarmVolumeToMax(app)
            if (saved >= 0) {
                savedAlarmVolume = saved
                done += "闹钟音量临时提到最大（原 $saved 档，停止后恢复）"
            } else {
                done += "闹钟音量已是最大或未调整"
            }
        }
        if (playLooping(app)) done += "循环响铃（USAGE_ALARM）" else done += "响铃未发声（没取到系统铃声）"
        if (vibrate) {
            NotifHaptics.vibratePattern(app, VIBRATE_PATTERN, repeat = 0)
            done += "循环震动"
        }
        if (postNotification(app, dur)) done += "高优先级通知（带「停止响铃」按钮）"
        else done += "通知（未授予通知权限，已跳过）"

        appCtx = app
        _ringing.value = true
        val stop = Runnable { stopInternal("响铃 ${dur} 秒已到，自动停止") }
        stopRunnable = stop
        main.postDelayed(stop, dur * 1000L)
        return done.joinToString(" + ")
    }

    /**
     * 停止响铃（幂等）。
     *
     * @param reason 写进日志与状态的原因；默认给通知栏按钮用
     * @return 之前是否真的在响
     */
    @Synchronized
    fun stop(reason: String = "手动停止"): Boolean = stopInternal(reason)

    private fun stopInternal(reason: String): Boolean {
        val was = _ringing.value
        _ringing.value = false
        stopRunnable?.let { main.removeCallbacks(it) }
        stopRunnable = null
        loopRunnable?.let { main.removeCallbacks(it) }
        loopRunnable = null

        val rt = ringtone
        ringtone = null
        if (rt != null) {
            runCatching { if (rt.isPlaying) rt.stop() }
                .onFailure { Log.w(TAG, "stop ringtone failed: ${it.message}") }
        }
        val ctx = appCtx
        if (ctx != null) {
            NotifHaptics.cancel(ctx)
            runCatching {
                ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_TAG, NOTIF_ID)
            }
        }
        if (savedAlarmVolume >= 0 && ctx != null) {
            restoreAlarmVolume(ctx, savedAlarmVolume)
        }
        savedAlarmVolume = -1
        if (was) {
            appCtx = null
            Log.i(TAG, "find ring stopped: $reason")
            ModuleRegistry.hostOrNull()?.log("找手机：响铃已停止（$reason）")
        }
        return was
    }

    // ---------------------------------------------------------------- 音量

    /**
     * 把闹钟流临时调到最大，返回原档位；原档位已是最大 / 调整失败返回 -1。
     *
     * 为什么不用一次 `setStreamVolume` 就完事：ColorOS 等 ROM 在后台会静默忽略不带 UI 标志的
     * `setStreamVolume`（2026-12-20 实测，音乐流如此，闹钟流同样可能中招）。这里先试一次到位，
     * 读回没变化就改走相对步进（静默步进仍被拦时才带 FLAG_SHOW_UI 弹出系统音量面板）。
     */
    private fun raiseAlarmVolumeToMax(ctx: Context): Int {
        val am = ctx.getSystemService(AudioManager::class.java) ?: return -1
        return try {
            val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            val before = am.getStreamVolume(AudioManager.STREAM_ALARM)
            if (max <= 0 || before < 0 || before >= max) return -1
            am.setStreamVolume(AudioManager.STREAM_ALARM, max, 0)
            if (am.getStreamVolume(AudioManager.STREAM_ALARM) >= max) return before

            var withUi = false
            var guard = 0
            while (guard++ < 64) {
                val cur = am.getStreamVolume(AudioManager.STREAM_ALARM)
                if (cur >= max) break
                am.adjustStreamVolume(
                    AudioManager.STREAM_ALARM,
                    AudioManager.ADJUST_RAISE,
                    if (withUi) AudioManager.FLAG_SHOW_UI else 0,
                )
                val next = am.getStreamVolume(AudioManager.STREAM_ALARM)
                if (next <= cur) {
                    if (withUi) break
                    withUi = true
                }
            }
            val after = am.getStreamVolume(AudioManager.STREAM_ALARM)
            if (after > before) before else -1
        } catch (t: Throwable) {
            Log.w(TAG, "raiseAlarmVolumeToMax failed: ${t.javaClass.simpleName}: ${t.message}")
            -1
        }
    }

    /** 停止后把闹钟音量还给用户原来的档位；静默失败只记日志，不打扰停止流程。 */
    private fun restoreAlarmVolume(ctx: Context, original: Int) {
        runCatching {
            val am = ctx.getSystemService(AudioManager::class.java) ?: return
            val cur0 = am.getStreamVolume(AudioManager.STREAM_ALARM)
            if (cur0 == original) return
            am.setStreamVolume(AudioManager.STREAM_ALARM, original, 0)
            if (am.getStreamVolume(AudioManager.STREAM_ALARM) == original) return
            var guard = 0
            while (guard++ < 64) {
                val cur = am.getStreamVolume(AudioManager.STREAM_ALARM)
                if (cur == original) break
                val dir = if (original > cur) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
                am.adjustStreamVolume(AudioManager.STREAM_ALARM, dir, 0)
                if (am.getStreamVolume(AudioManager.STREAM_ALARM) == cur) break
            }
        }.onFailure { Log.w(TAG, "restoreAlarmVolume failed: ${it.message}") }
    }

    // ---------------------------------------------------------------- 声音

    /**
     * 循环播放默认闹钟铃声。
     *
     * API 28+ 用 Ringtone 自带的 `isLooping`；26/27 没有这个属性，用 1 秒一次的看门狗在
     * 铃声停下时重新 play()，保证响铃期间不断声。
     */
    private fun playLooping(ctx: Context): Boolean {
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { rt.isLooping = true }
        }
        val played = runCatching { rt.play(); true }.getOrDefault(false)
        if (!played) {
            Log.w(TAG, "ringtone play failed")
            return false
        }
        ringtone = rt
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            val loop = object : Runnable {
                override fun run() {
                    if (!_ringing.value) return
                    val r = ringtone ?: return
                    runCatching { if (!r.isPlaying) r.play() }
                    main.postDelayed(this, 1000L)
                }
            }
            loopRunnable = loop
            main.postDelayed(loop, 1000L)
        }
        return true
    }

    // ---------------------------------------------------------------- 通知

    /** 通知是否可能真的弹出来（Android 13+ 需要运行时授权）。 */
    private fun canPost(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    private fun postNotification(ctx: Context, seconds: Int): Boolean {
        if (!canPost(ctx)) return false
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return false
        ensureChannel(ctx)

        val stopIntent = PendingIntent.getBroadcast(
            ctx,
            0,
            Intent(ctx, FindStopReceiver::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle("对方正在找这台手机")
            .setContentText("DualLink 正在响铃与震动，最长 ${seconds} 秒后自动停止")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .addAction(0, "停止响铃", stopIntent)
            .build()
        return runCatching {
            nm.notify(NOTIF_TAG, NOTIF_ID, n)
            true
        }.getOrDefault(false)
    }

    /**
     * 渠道静默 + 高重要级：声音由 [playLooping] 单独走 `USAGE_ALARM` 播放，
     * 渠道这里不能再自带提示音，否则响铃期间会叠两路声音。
     */
    private fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val ch = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = CHANNEL_DESC
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(ch)
        Log.i(TAG, "find channel created: $CHANNEL_ID")
    }
}

/**
 * 通知栏「停止响铃」按钮的落点。
 *
 * 独立接收器 + `exported=false` + 显式组件 PendingIntent（与 [com.duallink.app.media.MediaMirrorReceiver] 同款）：
 * 第三方应用无法伪造广播提前掐掉响铃，只能由用户点本应用通知上的按钮触发。
 */
class FindStopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != FindAlarm.ACTION_STOP) return
        FindAlarm.stop("通知栏点了「停止响铃」")
    }
}
