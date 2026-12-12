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

    /** #9 真活判据：最近一次通知回调在这么久以内，才算「此刻正在实时收通知」。 */
    private const val LIVE_WINDOW_MS = 5 * 60_000L

    /**
     * #9：超过这个时长一条通知回调都没有。这不能证明监听器死了（可能真的没人发通知），
     * 所以只作告警、不触发重绑；真正的死活由连接探针负责。
     */
    private const val STALE_WINDOW_MS = 6 * 3600_000L

    /** 连接探针连续失败这么多次才判「空壳」，避免单次 binder 抖动误触重绑。 */
    private const val PROBE_FAIL_LIMIT = 2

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

    /** 连接探针连续失败次数（#9）。成功一次即清零。 */
    private var probeFalseStreak = 0

    /**
     * #9 通知监听「真活」状态。
     *
     * 原来只有两条证据：授权位（用户给过权限）、instance != null（bind 曾经成功）。
     * 两者都不足以说明「此刻真的在收通知」——ColorOS 上监听器被静默解绑后，
     * instance 仍非空、权限仍显示已授予，但系统再也不派发回调。
     * 现在补两条证据：连接探针（能读系统通知列表才算连上）+ 最近回调时间戳。
     */
    enum class Freshness {
        /** 用户没给通知使用权，谈不上死活。 */
        NO_ACCESS,

        /** instance 为 null —— 系统从未完成 bind。 */
        NO_INSTANCE,

        /** 实例在但连接探针失败 —— 空壳，按掉线处理。 */
        DEAD,

        /** 连接活着，且 LIVE_WINDOW_MS 内真的收到了通知回调。 */
        LIVE,

        /** 连接活着，但最近没有通知回调（可能只是没人发通知，无法自证）。 */
        IDLE,

        /** 连接活着，却长时间一条回调都没有，疑似被系统静默拦截。 */
        STALE,
    }

    /** 判据入口：授权位 + 连接探针 + 最近回调时间戳三合一。 */
    fun freshness(ctx: Context): Freshness {
        if (!Prefs.isNotificationAccessGranted(ctx)) return Freshness.NO_ACCESS
        if (!NotifListenerService.hasInstance()) return Freshness.NO_INSTANCE
        if (!NotifListenerService.probeConnected()) return Freshness.DEAD
        val at = LinkHub.lastNotifAt
        // 进程重启后时间戳归零：只能说明「本进程内还没收到过」，不能当成死
        if (at <= 0L) return Freshness.IDLE
        val gap = System.currentTimeMillis() - at
        return when {
            gap <= LIVE_WINDOW_MS -> Freshness.LIVE
            gap <= STALE_WINDOW_MS -> Freshness.IDLE
            else -> Freshness.STALE
        }
    }

    /** 把判据翻成一句人话，日志和主页卡片共用，避免两处口径不一致。 */
    fun label(f: Freshness, lastNotifAt: Long = LinkHub.lastNotifAt): String = when (f) {
        Freshness.NO_ACCESS -> "真活判据：未授予通知使用权"
        Freshness.NO_INSTANCE -> "真活判据：监听器实例不存在（系统未完成绑定）"
        Freshness.DEAD -> "真活判据：实例在但连接探针失败（空壳，系统已不派发通知）"
        Freshness.LIVE -> "真活：最近收通知 ${agoText(System.currentTimeMillis() - lastNotifAt)}"
        Freshness.IDLE ->
            if (lastNotifAt <= 0L) "在线，但本进程内还没收到过通知（无法自证）"
            else "在线，最近收通知 ${agoText(System.currentTimeMillis() - lastNotifAt)}"
        Freshness.STALE ->
            "在线，但已 ${agoText(System.currentTimeMillis() - lastNotifAt)} 无任何通知回调（疑似被系统静默拦截）"
    }

    private fun agoText(gapMs: Long): String {
        if (gapMs < 60_000L) return "${(gapMs / 1000).coerceAtLeast(0)} 秒前"
        val min = gapMs / 60_000L
        if (min < 60) return "$min 分钟前"
        val h = min / 60
        if (h < 24) return "$h 小时前"
        return "${h / 24} 天前"
    }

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
                    val tail = if (consecutiveFailures > 0) "连续失败 $consecutiveFailures 次" else "无失败"
                    LinkHub.log("🩺 后台巡检 #$ticks：${label(freshness(ctx))}｜$tail")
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
        // #9：实例非空只是必要条件，不是充分条件。先过连接探针确认它真能读到系统
        // 通知列表；空壳实例（bind 挂了、回调不再派发）以前会被当成在线，
        // 于是自愈永远不会触发，用户只看到「监听器在线但消息不同步」。
        if (NotifListenerService.hasInstance() && NotifListenerService.probeConnected()) {
            probeFalseStreak = 0
            markAlive()
            return
        }
        if (NotifListenerService.hasInstance()) {
            // 单次失败不下结论：binder 抖动、系统刚回收连接都可能让探针失手一次
            probeFalseStreak += 1
            if (probeFalseStreak < PROBE_FAIL_LIMIT) {
                LinkHub.log(
                    "🩺 连接探针失败 $probeFalseStreak 次（${NotifListenerService.probeError()}），下一轮复核"
                )
                return
            }
            LinkHub.log(
                "🩺 连接探针连续 $probeFalseStreak 次失败：监听器是空壳（实例在、读不到通知列表），按掉线重绑"
            )
            probeFalseStreak = 0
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
