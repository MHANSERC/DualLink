package com.duallink.app.clip

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.widget.Toast

/**
 * 接收侧的「透明写入页」：后台直接写剪贴板没被系统确认时拉起，拿到焦点后再写一次。
 *
 * 为什么需要它：`OP_WRITE_CLIPBOARD` 在部分 ROM（实测 ColorOS 17.0.0）上由 AppOps 静默拦截——
 * 只有进程拿到前台身份才放行（系统日志 `clipboardAccessAllowed: op=30 result=false`），
 * `setPrimaryClip` 既不生效也不抛异常。所以后台写入失败时，必须让一个可见窗口短暂抢到焦点，
 * 以「前台进程」的身份重写一次；顺带这一页里回读剪贴板是可信的，才能真正校验写没写进去。
 *
 * 为什么没有任何界面：用户要的是「对端复制的内容出现在我剪贴板里」，不是一次页面跳转。
 * 结果只用 Toast（仅用户主动点击这次才提示）与日志反馈，页面拿到焦点、写完立刻消失。
 *
 * 任务隔离沿用 [ClipGrabActivity] 的方案（Manifest 里独立 taskAffinity + noHistory +
 * excludeFromRecents）：结束即 `finishAndRemoveTask()`，系统直接退回触发前的应用，
 * 不会把 DualLink 主界面搬出来，也不会留任务残影。
 */
class ClipApplyActivity : Activity() {

    /** 一次拉起内的探测状态；不能用「写一次就结束」，焦点回调比系统真正切焦点更早。 */
    private var attempts = 0
    private var finished = false

    /** 这次是用户点通知进来的（要给 Toast 反馈），还是后台兜底自动拉起的（保持安静）。 */
    private var userTap = false

    private val ui = Handler(Looper.getMainLooper())

    private val probe = Runnable { probeOnce() }

    /** 硬超时：这页挡在用户面前，任何路径都不许久留。 */
    private val hardStop = Runnable { settle(ClipSync.Outcome(false, "写入超时，未确认生效")) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        userTap = intent?.getBooleanExtra(EXTRA_USER_TAP, false) ?: false

        // ① 不吃触摸：这一页只为拿焦点，滑动/点击必须照常落到下面的应用
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        // ② 背景强制透明：个别 ROM 的 Translucent 主题仍会画一层，观感是「闪一下白」
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        // ③ 关掉窗口动画：写入是「一瞬间的事」，过渡动画本身就是干扰
        window.attributes = window.attributes.apply { windowAnimations = 0 }

        // 个别 ROM 的透明页收不到 onWindowFocusChanged，先按固定延迟探一次
        ui.postDelayed(probe, FIRST_PROBE_DELAY_MS)
        ui.postDelayed(hardStop, HARD_TIMEOUT_MS)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // 焦点到了就立刻写（比固定延迟更早）；但写入未确认时仍会重试，见 probeOnce
        if (hasFocus && !finished && attempts == 0) {
            ui.removeCallbacks(probe)
            ui.post(probe)
        }
    }

    private fun probeOnce() {
        if (finished) return
        ui.removeCallbacks(probe)
        attempts++

        val out = ClipSync.applyPendingInForeground(this)
        // 只有「刚拿到焦点、回读还没跟上」才值得重试；过期、剪贴板不可用都是终态
        if (!out.ok && out.retryable && attempts < MAX_ATTEMPTS) {
            ui.postDelayed(probe, RETRY_MS)
            return
        }
        settle(out)
    }

    private fun settle(out: ClipSync.Outcome) {
        if (finished) return
        finished = true
        ui.removeCallbacksAndMessages(null)

        // 兜底链的收口交给 ClipSync：成功就撤掉通知，失败按「用户点进来/自动兜底」分别处理
        ClipSync.onApplyFinished(applicationContext, out.ok, out.message, userTap)

        if (userTap && out.message.isNotEmpty()) {
            // 用户点了通知，必须有可见反馈；用 applicationContext，Toast 不会随窗口被回收
            Toast.makeText(applicationContext, out.message, Toast.LENGTH_SHORT).show()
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
        /** 这次拉起是不是用户点通知触发的（true 时给 Toast 反馈）。 */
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
