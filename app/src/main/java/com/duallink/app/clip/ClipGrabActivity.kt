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
 * P2 的「透明抓取页」：QS 磁贴 / 前台通知按钮点下去后拉起，拿到焦点 → 读剪贴板 → 发帧 → 立刻消失。
 *
 * 为什么必须是 Activity 而不是服务里读：引擎侧 `READ_CLIPBOARD` 是 foreground 门，
 * 只有拿到焦点窗口的进程才放行（AOSP `ClipboardService.clipboardAccessAllowed`）。
 * 磁贴（TileService）和前台服务都没有焦点，在那边读到的永远是空。
 *
 * 为什么没有任何界面：用户点的是「现在就把剪贴板送过去」，再点第二下没有意义。
 * 结果只用 Toast 反馈，不驻留 —— 成功时不 snackbar、不通知，用户要的就是安静。
 * 无 UI 页面不新建 style，主题直接挂系统半透明（见 Manifest）。
 */
class ClipGrabActivity : Activity() {

    /**
     * 一次拉起内的探测状态。
     *
     * 不能用「读一次就结束」：`onWindowFocusChanged(true)` 比系统侧 `focusedWindow` 真正切到本窗口
     * 更早，那一刻 `getPrimaryClip()` 仍是静默 null。真机日志实测——窗口 32.520 画出首帧、
     * 32.588 就收到焦点回调并读空、32.596 结束，中间只有 76ms，系统还没来得及把焦点记到我们头上。
     * 所以读到空只是「还太早」，要再等一小会儿重试，而不是直接判失败。
     */
    private var attempts = 0
    private var finished = false

    private val ui = Handler(Looper.getMainLooper())

    private val probe = Runnable { probeOnce() }

    /** 硬超时：这页挡在用户面前，任何路径都不许活过 1.6s。 */
    private val hardStop = Runnable { finishOnce(ClipSync.Outcome(false, "没读到剪贴板，已取消")) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // ① 不吃触摸：透明页只为拿焦点，滑动/点击必须照常落到下面的应用。
        //    少了这一行，页面过渡的几百毫秒里所有触摸都被这个全屏透明窗口吃掉，
        //    用户看到的就是「划了没反应，得划两三次」。
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        // ② 背景强制透明：个别 ROM 的 Translucent 主题仍会画一层，观感是「闪一下白」。
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        // ③ 关掉窗口动画：系统默认给 Activity 切换配 FROM_STYLE 全屏过渡，
        //    对一次「点一下就完」的动作来说，这个过渡本身就是干扰。
        window.attributes = window.attributes.apply { windowAnimations = 0 }

        // 个别 ROM 的透明页收不到 onWindowFocusChanged，先按固定延迟探一次。
        ui.postDelayed(probe, FIRST_PROBE_DELAY_MS)
        ui.postDelayed(hardStop, HARD_TIMEOUT_MS)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // 焦点到了就立刻开始探测（比固定延迟更早），但读到空仍会继续重试
        if (hasFocus && !finished && attempts == 0) {
            ui.removeCallbacks(probe)
            ui.post(probe)
        }
    }

    private fun probeOnce() {
        if (finished) return
        ui.removeCallbacks(probe)
        attempts++

        val out = ClipSync.grabAndSend(this)
        // 只有「剪贴板还没可读」值得重试；模块停用、链路断开、内容被拦都是终态，重试没意义
        if (!out.ok && out.retryable && attempts < MAX_ATTEMPTS) {
            ui.postDelayed(probe, RETRY_MS)
            return
        }
        finishOnce(out)
    }

    private fun finishOnce(out: ClipSync.Outcome) {
        if (finished) return
        finished = true
        ui.removeCallbacksAndMessages(null)
        if (out.message.isNotEmpty()) {
            // 用 applicationContext：Activity 马上要走，挂在它上面的 Toast 会随窗口一起被回收
            Toast.makeText(applicationContext, out.message, Toast.LENGTH_SHORT).show()
        }
        // 这一页独占一个任务（见 Manifest 的 taskAffinity），任务里只有它自己。
        // 用 finishAndRemoveTask 而不只是 finish：把任务一并撤掉，系统才会直接退回用户触发前的
        // 那个应用；只 finish 的话，个别 ROM 会留一个空任务并短暂显示任务快照，观感就是「残影」。
        finishAndRemoveTask()
        @Suppress("DEPRECATION")
        overridePendingTransition(0, 0)
    }

    override fun onDestroy() {
        ui.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private companion object {
        /** 首次探测延迟：等系统把焦点窗口真正切过来。 */
        const val FIRST_PROBE_DELAY_MS = 250L
        /** 两次探测的间隔。 */
        const val RETRY_MS = 120L
        /** 最多探测次数：250 + 120×5 ≈ 850ms，够覆盖慢 ROM 的焦点延迟。 */
        const val MAX_ATTEMPTS = 6
        /** 硬超时。 */
        const val HARD_TIMEOUT_MS = 1600L
    }
}
