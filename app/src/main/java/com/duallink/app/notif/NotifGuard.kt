package com.duallink.app.notif

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.duallink.app.link.LinkHub
import com.duallink.app.prefs.Prefs

/**
 * 通知监听器守护（v1.1-beta8，待办清单阶段一第 3 项收口）。
 *
 * ## 为什么需要它
 *
 * beta7 只在三个「用户看得见」的时机请求重绑：Activity.onResume、手动点按钮、
 * onListenerDisconnected。但阶段一第 3 项要解决的正是**后台**场景：
 * ColorOS 移植包上 `OplusAppStartupManager` 会拦 system uid 的 bind
 * （日志：`prevent start com.duallink.app ... by android callingUid 1000, Type bsfn`），
 * 而后台/熄屏时没有任何一方会去推一把，监听器就一直停在 ServiceRecord.app=null。
 *
 * 这里的做法不是跟 ROM 硬碰，而是**用前台服务进程当支点，把重绑变成持续动作**：
 *
 * 1. **周期巡检**：前台服务（LinkService，connectedDevice FGS）常驻，每 60s 查一次
 *    「授权已授予 && 没有监听器实例」。命中就 requestRebind，并 16s 后判读结果。
 *    ROM 的拦截是有时间窗的（进程活跃、刚被唤醒、用户交互后策略会放宽），
 *    单次请求可能被拒，但周期性重试总能撞上放行的窗口 —— 这正是 beta7 缺的部分。
 *
 * 2. **亮屏/解锁即时补绑**：这两个时机系统刚处理完用户交互，
 *    AppStartupManager 的 bsfn 判定最容易放行，成功率明显高于随机时刻。
 *    接收器只能动态注册（SCREEN_ON / USER_PRESENT 不在 Android 8+ 隐式广播豁免名单里），
 *    而 FGS 在跑恰好保证了进程活着、接收器有效。
 *
 * 3. **可观测**：attempts / failures 暴露给主页卡片，
 *    连续失败时界面直接引导用户去放行自启动，而不是让用户对着「授权已给但没生效」发呆。
 *
 * ## 边界
 *
 * 这一层不解决「用户压根没给通知使用权」（那是权限引导的事），
 * 也不解决「ROM 把整个进程冻结」（那是保活/CDM 的事）。
 * 它只负责把「授权在、但 bind 没成」这个窗口尽量焊死。
 */
object NotifGuard {

    /** 巡检间隔。与 requestRebind 内部的 30s 节流配合，不会刷爆系统。 */
    private const val TICK_MS = 60_000L

    /** 首次巡检延迟：进程刚起时先让系统的 bind 流程走一段，避免白试一次。 */
    private const val FIRST_TICK_MS = 8_000L

    /** 请求重绑后多久判读结果。实测 ColorOS 上 bind 完成约需 10s，留到 16s 再下结论。 */
    private const val VERDICT_MS = 16_000L

    /** 亮屏/解锁触发的去抖（与解锁后紧跟的 onResume 撞车时只算一次）。 */
    private const val KICK_GAP_MS = 4_000L

    private val handler = Handler(Looper.getMainLooper())
    private var appCtx: Context? = null
    private var receiver: BroadcastReceiver? = null
    private var lastKickAtMs = 0L

    /** 累计尝试重绑次数（仅进程内，重启归零）。 */
    @Volatile
    var attempts: Int = 0
        private set

    /** 连续未生效次数。成功一次即清零。 */
    @Volatile
    var consecutiveFailures: Int = 0
        private set

    /** 最近一次确认监听器在线的时刻（elapsedRealtime，0 表示本进程内还没成功过）。 */
    @Volatile
    var lastAliveAtMs: Long = 0L

    /** 巡检轮次。只用于心跳日志，进程内有效。 */
    private var ticks: Int = 0
        private set

    val isRunning: Boolean get() = appCtx != null

    /** 幂等启动。重复调用（服务重建、Activity 重建）不会叠加巡检。 */
    fun start(ctx: Context) {
        if (appCtx != null) return
        val app = ctx.applicationContext
        appCtx = app
        registerScreenReceiver(app)
        handler.postDelayed(tick, FIRST_TICK_MS)
        LinkHub.log(
            "🩺 通知监听守护已启动（每 ${TICK_MS / 1000}s 巡检，亮屏/解锁再补一次）"
        )
    }

    fun stop() {
        if (appCtx == null) return
        handler.removeCallbacksAndMessages(null)
        receiver?.let { r -> runCatching { appCtx?.unregisterReceiver(r) } }
        receiver = null
        appCtx = null
    }

    /**
     * 外部时机触发一次检查（亮屏 / 解锁 / 开机后补一刀）。
     * 内部仍受 Prefs 权限、实例状态与 requestRebind 的 30s 节流三重约束。
     */
    fun kick(reason: String) {
        val ctx = appCtx ?: return
        val now = SystemClock.elapsedRealtime()
        if (now - lastKickAtMs < KICK_GAP_MS) return
        lastKickAtMs = now
        check(ctx, reason)
    }

    private val tick = object : Runnable {
        override fun run() {
            val ctx = appCtx
            if (ctx != null) {
                ticks += 1
                check(ctx, "guard")
                // 首轮 + 每 5 轮（约 5 分钟）留一条心跳。
                // 一是证明后台巡检真的还在跑（ColorOS 冻结后台定时器时这里会断掉，
                // 断了就说明要靠亮屏/链路事件补），二是补上 beta7 遗留的
                // 「通知监听真活判据」——之前只有连上的那一刻打一条日志。
                if (ticks == 1 || ticks % 5 == 0) {
                    val alive = NotifListenerService.hasInstance()
                    val tail = if (consecutiveFailures > 0) "连续失败 $consecutiveFailures 次" else "无失败"
                    LinkHub.log("🩺 后台巡检 #$ticks：监听器" + (if (alive) "在线" else "未就绪") + "，$tail")
                }
            }
            handler.postDelayed(this, TICK_MS)
        }
    }

    /**
     * 单次检查。三种出口：
     * - 没授权：什么都不做（这是权限引导的事，自愈无从谈起）
     * - 实例在：记录成功，清零失败计数
     * - 实例不在：请求重绑 + 延时判读
     */
    private fun check(ctx: Context, reason: String) {
        if (!Prefs.isNotificationAccessGranted(ctx)) {
            if (consecutiveFailures != 0) consecutiveFailures = 0
            return
        }
        if (NotifListenerService.hasInstance()) {
            markAlive()
            return
        }
        // requestRebind 返回 false 只意味着撞上 30s 节流，不算一次尝试
        if (!NotifListenerService.requestRebind(ctx, reason)) return

        attempts += 1
        val seq = attempts
        LinkHub.log("🩺 自愈第 $seq 次尝试（$reason）")
        handler.postDelayed({
            if (NotifListenerService.hasInstance()) {
                markAlive()
            } else {
                consecutiveFailures += 1
                LinkHub.log(
                    "🩺 自愈第 $seq 次未生效（连续失败 $consecutiveFailures 次）——" +
                        "ROM 仍在拦 system 侧后台 bind"
                )
            }
        }, VERDICT_MS)
    }

    /** 监听器真正连上时由 NotifListenerService.onListenerConnected 回填。 */
    fun noteListenerConnected() = markAlive()

    private fun markAlive() {
        consecutiveFailures = 0
        lastAliveAtMs = SystemClock.elapsedRealtime()
    }

    private fun registerScreenReceiver(app: Context) {
        if (receiver != null) return
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                when (i?.action) {
                    Intent.ACTION_SCREEN_ON -> kick("screen_on")
                    Intent.ACTION_USER_PRESENT -> kick("user_present")
                }
            }
        }
        val f = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        runCatching {
            // SCREEN_ON / USER_PRESENT 都是 protected broadcast，只有 system 能发，
        // 第三方伪造不了；但用 RECEIVER_NOT_EXPORTED 在 ColorOS 后台实测收不到
        //（熄屏亮屏五轮，一条日志都没有），改成 EXPORTED 才能拿到系统广播。
        ContextCompat.registerReceiver(app, r, f, ContextCompat.RECEIVER_EXPORTED)
            receiver = r
        }.onFailure {
            // 注册失败不影响周期巡检这一路，这里只记一笔
            LinkHub.log("⚠️ 亮屏/解锁监听注册失败：${it.javaClass.simpleName}")
        }
    }
}
