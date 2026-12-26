package com.duallink.app.otp

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.widget.Toast
import com.duallink.app.clip.ClipSync

/**
 * 验证码复制的透明写入页：拿到焦点后把验证码写进剪贴板，写完立刻消失。
 *
 * 两种拉起来源：
 * 1. 用户点镜像通知上的「复制验证码」按钮 —— 点击自身是前台手势，页面一起来就能写，
 *    成功后 Toast「已复制验证码」；
 * 2. 后台自动复制时直接写剪贴板未被确认（ColorOS 17 等 ROM 的 AppOps 前台门）——
 *    静默拉起补写，不给 Toast，成功与否只写日志并按开关撤通知。
 *
 * 样式完全沿用剪贴板同步的 ClipApplyActivity：透明、不吃触摸、零动画、
 * 独立 taskAffinity + noHistory + excludeFromRecents，结束即 finishAndRemoveTask()，
 * 系统直接退回触发前的应用，不会把 DualLink 主界面搬出来。
 */
class OtpCopyActivity : Activity() {

    /** 一次拉起内的探测状态；焦点回调可能比系统真正切焦点更早，不能写一次就结束。 */
    private var attempts = 0
    private var finished = false

    /** true = 用户点通知按钮进来的（成功/失败都要 Toast 反馈）；false = 后台自动补写（保持安静）。 */
    private var userTap = false
    private var code = ""
    private var notifId = ""

    private val ui = Handler(Looper.getMainLooper())
    private val probe = Runnable { probeOnce() }
    private val hardStop = Runnable { settle(false) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        code = intent?.getStringExtra(EXTRA_CODE).orEmpty()
        notifId = intent?.getStringExtra(EXTRA_NOTIF_ID).orEmpty()
        userTap = intent?.getBooleanExtra(EXTRA_USER_TAP, false) ?: false

        // 内容缺失（PendingIntent 被清理/异常启动）：没有可写的东西，直接退出，不崩也不提示
        if (code.isEmpty()) {
            finishAndRemoveTask()
            return
        }

        // ① 不吃触摸：这一页只为拿焦点，滑动/点击必须照常落到下面的应用
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        // ② 背景强制透明：个别 ROM 的 Translucent 主题仍会画一层，观感是「闪一下白」
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        // ③ 关掉窗口动画：写入是一瞬间的事，过渡动画本身就是干扰
        window.attributes = window.attributes.apply { windowAnimations = 0 }

        // 个别 ROM 的透明页收不到 onWindowFocusChanged，先按固定延迟探一次
        ui.postDelayed(probe, FIRST_PROBE_DELAY_MS)
        ui.postDelayed(hardStop, HARD_TIMEOUT_MS)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // 焦点到了就立刻写（比固定延迟更早）；未确认时仍会按 probeOnce 里的重试节奏再试
        if (hasFocus && !finished && attempts == 0) {
            ui.removeCallbacks(probe)
            ui.post(probe)
        }
    }

    private fun probeOnce() {
        if (finished) return
        ui.removeCallbacks(probe)
        attempts++

        when (OtpCopier.writeInForeground(this, code)) {
            // 回读一致才算成功
            ClipSync.WriteResult.VERIFIED -> settle(true)

            // 前台身份下回读仍不一致：可能焦点还没完全切过来，值得再试几次
            ClipSync.WriteResult.UNVERIFIED -> {
                if (attempts < MAX_ATTEMPTS) ui.postDelayed(probe, RETRY_MS) else settle(false)
            }

            ClipSync.WriteResult.UNAVAILABLE -> settle(false)
        }
    }

    private fun settle(ok: Boolean) {
        if (finished) return
        finished = true
        ui.removeCallbacksAndMessages(null)

        OtpCopier.onPageFinished(applicationContext, code, notifId, ok, userTap)

        if (userTap) {
            // 用户主动点了按钮，必须有可见反馈；用 applicationContext，Toast 不随窗口被回收
            Toast.makeText(
                applicationContext,
                if (ok) "已复制验证码" else "复制失败，请重试",
                Toast.LENGTH_SHORT,
            ).show()
        }

        finishAndRemoveTask()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    override fun onDestroy() {
        ui.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_CODE = "code"
        const val EXTRA_NOTIF_ID = "notif_id"
        const val EXTRA_USER_TAP = "user_tap"

        /** 首次写入延迟：等系统把焦点窗口真正切过来。 */
        private const val FIRST_PROBE_DELAY_MS = 250L

        /** 两次写入尝试的间隔。 */
        private const val RETRY_MS = 120L

        /** 最多尝试次数：250 + 120×5 ≈ 850ms，够覆盖慢 ROM 的焦点延迟。 */
        private const val MAX_ATTEMPTS = 6

        /** 硬超时。 */
        private const val HARD_TIMEOUT_MS = 1600L
    }
}
