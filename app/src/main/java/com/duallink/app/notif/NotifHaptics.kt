package com.duallink.app.notif

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log

/**
 * 镜像通知到达时的本机触感反馈（M0 #7 震动可用性）。
 *
 * 为什么不能只靠通知渠道的 enableVibration：
 * 实测备用机（Redmi Note 12 Turbo / ColorOS 17 移植包）收到 duallink_mirror
 * （IMPORTANCE_HIGH、mVibrationEnabled=true）的镜像通知时，VibratorManagerService
 * 没有任何 NOTIFICATION usage 记录；同一台机器上 QQ 的通知却能正常触发震动。
 * 说明系统层会按厂商策略抑制第三方渠道的通知震动，移植包上更不可靠。
 *
 * 因此这里改为 App 主动调用 Vibrator：不依赖用户的通知震动开关，
 * 也不受渠道被系统降级的影响。需要在 Manifest 声明 VIBRATE 权限（install-time 普通权限）。
 */
object NotifHaptics {

    private const val TAG = "DualLink-Haptics"

    /** 单次通知提醒的默认时长；短、可感知，又不会在连续镜像时显得吵。 */
    private const val DEFAULT_MS = 400L

    /**
     * 触发一次震动。任何异常（无振动器、被系统策略拦截、权限缺失）都只记日志，
     * 绝不能让触感反馈把通知渲染流程带崩。
     */
    fun vibrateOnce(ctx: Context, ms: Long = DEFAULT_MS) {
        try {
            val vibrator = resolveVibrator(ctx) ?: run {
                Log.w(TAG, "no vibrator on this device, skip haptics")
                return
            }
            if (!vibrator.hasVibrator()) {
                Log.w(TAG, "vibrator reported hasVibrator=false, skip haptics")
                return
            }
            val effect = VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE)
            // 关键：必须声明 usage=NOTIFICATION。
            // 不声明时默认按 TOUCH 处理，而系统触感开关关闭（haptic_feedback_enabled=0）
            // 或「触感反馈」被调低时，这次震动会被 VibratorManagerService 直接判为
            // ignored_for_settings（实测主力机 HyperOS 就是这样被吞掉的）。
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                    vibrator.vibrate(
                        effect,
                        VibrationAttributes.createForUsage(VibrationAttributes.USAGE_NOTIFICATION),
                    )
                }
                else -> {
                    vibrator.vibrate(
                        effect,
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                }
            }
            Log.i(TAG, "vibrate ok, ms=$ms, amplitudeControl=${vibrator.hasAmplitudeControl()}")
        } catch (e: Exception) {
            // SecurityException（权限被移除）、VibratorIdNotFound 等都吞掉，只留痕。
            Log.w(TAG, "vibrate failed: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /**
     * 触发一段震动节奏（#20 防丢报警用）。
     *
     * 与 [vibrateOnce] 同一套 usage 约定，只是把 `createOneShot` 换成 `createWaveform`：
     * 丢手机时手机多半在包里或隔着房间，一次短震摸不出来，需要三段式「震-停-震」。
     *
     * @param timings 交替表示「静默时长, 震动时长, 静默时长, …」，单位毫秒，首项通常为 0
     * @param repeat 从 timings 的第几项开始循环；-1 表示只播一遍
     */
    fun vibratePattern(ctx: Context, timings: LongArray, repeat: Int = -1) {
        if (timings.isEmpty()) return
        try {
            val vibrator = resolveVibrator(ctx) ?: run {
                Log.w(TAG, "no vibrator on this device, skip haptics")
                return
            }
            if (!vibrator.hasVibrator()) {
                Log.w(TAG, "vibrator reported hasVibrator=false, skip haptics")
                return
            }
            val effect = VibrationEffect.createWaveform(timings, repeat)
            // usage 必须显式声明 NOTIFICATION/ALARM：默认按 TOUCH 处理会被系统触感开关吞掉
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> {
                    vibrator.vibrate(
                        effect,
                        VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM),
                    )
                }
                else -> {
                    vibrator.vibrate(
                        effect,
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build(),
                    )
                }
            }
            Log.i(TAG, "vibrate pattern ok, steps=${timings.size}, repeat=$repeat")
        } catch (e: Exception) {
            Log.w(TAG, "vibrate pattern failed: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    /**
     * 取消当前正在进行的震动（「找手机」停止响铃时用）。
     *
     * `createWaveform(..., repeat = 0)` 的循环震动不会自己结束，停止时必须显式 cancel，
     * 否则铃声停了手机还在抖。
     */
    fun cancel(ctx: Context) {
        try {
            resolveVibrator(ctx)?.cancel()
        } catch (e: Exception) {
            Log.w(TAG, "cancel vibration failed: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun resolveVibrator(ctx: Context): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }
}
