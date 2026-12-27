package com.duallink.app.clip

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.duallink.app.R
import com.duallink.app.link.LinkHub
import com.duallink.app.link.LinkService
import com.duallink.app.link.LinkState
import com.duallink.app.module.ModuleRegistry
import com.duallink.app.module.builtin.ClipModule
import com.duallink.app.rom.OverlayAccess
import com.duallink.proto.JsonFlat
import com.duallink.proto.Paths

/**
 * 剪贴板同步（P2：手动拉取 / 自动落地）。
 *
 * 为什么是「手动拉取」：引擎侧 `READ_CLIPBOARD` 是 foreground 门（AOSP
 * `ClipboardService.clipboardAccessAllowed`），后台进程调 `getPrimaryClip()` 静默返回 null。
 * 所以「别的 App 一复制就自动捕获」普通应用做不到，能做的是用户在需要的那一刻点一下。
 *
 * 写侧原本以为相反：`OP_WRITE_CLIPBOARD` 源码注释写明「Writing is allowed without focus」，
 * 于是接收端改为「收到即自动写入」（用户已确认的 K-14 放开方案），不再挂确认通知。
 * 但真机实测（ColorOS 17.0.0 / Android 17）后台写会被系统 AppOps 静默拦截：
 * `setPrimaryClip` 不抛异常、也不生效，系统侧只留一行 `clipboardAccessAllowed: op=30 result=false`。
 * 所以接收侧改成三级兜底（凭据过滤与时间戳 TTL 两条拒收仍不放开，命中即不写入）：
 * ① 直接写入 + 回读校验：回读一致才算成功，杜绝「没写进去却记成功」；
 * ② 回读不一致 → 拉起 [ClipApplyActivity] 抢焦点，以进程前台身份补写并再次回读校验；
 * ③ 透明页补写仍失败（或被后台启动限制拦下）→ 降级为「点击写入本机剪贴板」通知。
 * 设置项「收到对端剪贴板立即写入」关掉后退回旧的「挂通知 → 点一下才写」。
 */
object ClipSync {

    private const val CH_ID = "duallink_clip"
    private const val NOTIF_ID = 2001

    /**
     * 是否已授权「显示在其他应用上层」这条判定线的等待参数。
     *
     * 未授权时沿用 350ms：多等没有意义，系统的 AppOps 门压根不放行，回读永远空。
     * 已授权时放宽到 600ms + 250ms：进程带可见窗口后系统真会落盘并回调，
     * 但回调/落盘与「写入返回」之间可能差一拍，等太短会把真写入误判成未确认。
     * 注意这只放宽**等待时间**，不放宽判定口径：仍要回读一致或收到系统回调才算成功。
     */
    private const val OBSERVE_BLOCKED_MS = 350L
    private const val OBSERVE_VISIBLE_MS = 600L
    private const val OBSERVE_EXTRA_MS = 250L

    /** 拒收提示通知：与待确认通知分开 id，两种提示不会互相顶掉。 */
    private const val CH_ID_REJECT = "duallink_clip_reject"
    private const val NOTIF_ID_REJECT = 2002

    /** 「写入本机剪贴板」通知落点的请求码：与发送侧磁贴(1)/常驻通知(2) 分开，避免 PendingIntent 撞车。 */
    private const val REQUEST_CODE_APPLY = 3

    /** 透明页兜底看门狗：到点还没有结果，说明页面根本没起来（被后台启动限制拦下）。 */
    private const val FOCUS_TIMEOUT_MS = 3000L

    /** 写入时给 ClipData 打的标签：只在系统侧展示用，不含内容。 */
    private const val CLIP_LABEL = "DualLink"

    /**
     * 待写入的对端片段。
     *
     * 两个来源：①「通知确认」模式收到帧时直接挂出；②自动写入模式的后台兜底链
     * （见 [fallbackToFocusPage]）临时写入，供透明页与最后一档通知共用同一份内容。
     *
     * 只放内存：进程被杀时本通知也会一起消失，两者生命周期天然一致；
     * 落盘反而会出现「通知没了但旧片段还在，下次被误确认」的错配。
     */
    @Volatile
    private var pending: Pending? = null

    /** 兜底链要在服务线程与透明页主线程之间排程，统一走主线程 Handler。 */
    private val ui = Handler(Looper.getMainLooper())

    /** 透明页兜底用的应用上下文：看门狗到点时调用方早就不在了，不能依赖外层 ctx。 */
    @Volatile
    private var fallbackCtx: Context? = null

    /**
     * 透明页兜底看门狗。
     *
     * 后台启动 Activity 在部分 ROM 上会被 BAL 静默拦掉（不抛异常、页面也不出现），
     * 若只等透明页回调，这个分支就永远没有下文、内容石沉大海。到点没结果直接降级为通知。
     */
    private val focusWatchdog = Runnable {
        val ctx = fallbackCtx
        if (ctx == null) {
            LinkHub.log("透明页补写超时，且没有可用上下文，无法降级为通知")
            return@Runnable
        }
        LinkHub.log("透明页补写超时未返回（页面可能被后台启动限制拦下），降级为点击写入通知")
        degradeToNotice(ctx, "透明页未能拉起")
    }

    /** 对端发来、等待用户确认写入本机剪贴板的片段。 */
    data class Pending(val text: String, val ts: Long)

    /**
     * 发送结果。ok=false 时 message 直接给用户看（Toast）。
     *
     * retryable 只有一种含义：**现在读不到不代表剪贴板是空的，可能只是焦点还没落到本窗口**。
     * 透明页据此决定「再等 120ms 重读一次」还是「就此结束」。模块停用、链路断开、内容被拦
     * 都是终态，重试一百次也是一样的结果，必须 retryable=false。
     */
    data class Outcome(val ok: Boolean, val message: String, val retryable: Boolean = false)

    // ---------------------------------------------------------------- 发送侧

    /**
     * 读本机剪贴板并发送。
     *
     * **必须在有焦点窗口的 Activity 里调用**（见 [ClipGrabActivity]）：服务、磁贴、广播
     * 都没有焦点，读出来是空。
     */
    fun grabAndSend(ctx: Context): Outcome {
        // 模块开关是三个入口（磁贴 / 通知按钮 / 透明页）共用的唯一口径：
        // 停用后连剪贴板都不读，直接拒绝，避免「读了、拦了、才提示模块已关」的多余副作用
        if (!ModuleRegistry.isEnabled(ctx, ClipModule.MODULE_ID)) {
            LinkHub.log("剪贴板同步中止：模块已停用（${ClipModule.MODULE_ID}）")
            return Outcome(false, "剪贴板同步模块已在设置中关闭")
        }
        if (LinkHub.state != LinkState.CONNECTED || LinkHub.session == null) {
            LinkHub.log("剪贴板同步中止：链路未连接")
            return Outcome(false, "链路未连接，剪贴板未发送")
        }
        val cm = ctx.getSystemService(ClipboardManager::class.java)
        if (cm == null) {
            LinkHub.log("剪贴板同步中止：系统剪贴板服务不可用")
            return Outcome(false, "剪贴板不可用")
        }
        // hasPrimaryClip 一样过 focus 门：真机上剪贴板明明有内容、它照样返回 false（实测
        // 14:43:54 那条，两次 false 之后同一页就发出了 7 字）。所以它只能证明「这次确实被拒」，
        // 无法区分「剪贴板真空」和「焦点还没到」，不能拿它做提前结束的判断依据。
        val has = runCatching { cm.hasPrimaryClip() }.getOrDefault(false)
        val clip = runCatching { cm.primaryClip }.getOrNull()
        if (clip == null || clip.itemCount == 0) {
            LinkHub.log("剪贴板读取被拒（hasPrimaryClip=$has）：焦点未落到本窗口或剪贴板为空，稍后重试")
            return Outcome(false, "剪贴板为空或不可读", retryable = true)
        }
        val text = runCatching { clip.getItemAt(0).coerceToText(ctx).toString() }.getOrNull()
        if (text.isNullOrBlank()) {
            LinkHub.log("剪贴板内容为空（hasPrimaryClip=$has），等焦点再试")
            return Outcome(false, "剪贴板为空或不可读", retryable = true)
        }
        val veto = ClipGuard.check(text, ClipModule.sensitiveFilterEnabled(ctx))
        if (veto != null) {
            LinkHub.log("剪贴板同步已拦截：${veto.reason}")
            return Outcome(false, "已拦截：${veto.reason}")
        }
        return send(text!!)
    }

    /** 真正发帧。不含读取剪贴板，便于将来别的入口（主页按钮 / 分享菜单）复用。 */
    fun send(text: String): Outcome {
        // 复用入口拿不到 Context，从模块宿主取：宿主未挂时视为「无法判定」，按启用处理，
        // 不让一个还没初始化的宿主把功能挡死
        val ctx = ModuleRegistry.hostOrNull()?.context
        if (ctx != null && !ModuleRegistry.isEnabled(ctx, ClipModule.MODULE_ID)) {
            LinkHub.log("剪贴板同步中止：模块已停用（${ClipModule.MODULE_ID}）")
            return Outcome(false, "剪贴板同步模块已在设置中关闭")
        }
        val s = LinkHub.session
        if (LinkHub.state != LinkState.CONNECTED || s == null) {
            return Outcome(false, "链路未连接，剪贴板未发送")
        }
        val body = JsonFlat.encode(
            linkedMapOf(
                "v" to 1,
                "ts" to System.currentTimeMillis(),
                "len" to text.length,
                "text" to text,
            )
        )
        s.sendText(Paths.CLIP_TEXT, body)
        // 内容不进日志（K-14：剪贴板可能夹带凭据），只记长度
        LinkHub.log("→ 已发送剪贴板 ${text.length} 字")
        return Outcome(true, "已发送 ${text.length} 字到对端")
    }

    // ---------------------------------------------------------------- 接收侧

    /** 处理 `/clip/text` 帧：过滤 → 校验时效 → 自动写入（或退回通知确认）。 */
    fun onIncoming(ctx: Context, map: Map<String, Any?>) {
        // 正常路径上停用的模块已经在注册表被丢弃；这里再判一次，是为了兜住「模块被停用那一刻
        // 已入队、尚未分发的帧」——否则关掉开关后还会冒出一条待确认通知，看起来像开关没生效
        if (!ModuleRegistry.isEnabled(ctx, ClipModule.MODULE_ID)) {
            LinkHub.log("← 对端剪贴板被丢弃：模块已停用（${ClipModule.MODULE_ID}）")
            return
        }
        val text = map["text"] as? String
        val ts = (map["ts"] as? Number)?.toLong() ?: System.currentTimeMillis()
        // 过滤、时效、两种写入模式的分岔全在 ([ClipPolicy.decide]) 里，这里只负责产生副作用
        val decision = ClipPolicy.decide(
            raw = text,
            ts = ts,
            now = System.currentTimeMillis(),
            autoApply = ClipModule.autoApplyEnabled(ctx),
            filterSensitive = ClipModule.sensitiveFilterEnabled(ctx),
            ttlMs = ClipModule.ttlMs(ctx),
        )
        when (decision) {
            is ClipPolicy.Reject -> {
                LinkHub.log("← 对端剪贴板未写入：${decision.reason}")
                // 拒收不再完全静默：自动写入模式下没有确认环节，不给一条提示用户会以为「发了但没到」
                notifyRejected(ctx, decision.reason)
            }

            is ClipPolicy.Write -> {
                // ① 直接写入 + 回读校验：只有回读一致才算真写进去
                when (writeObserved(ctx, decision.text)) {
                    WriteResult.VERIFIED -> {
                        // 不弹通知、不弹 Toast：自动写入的意义就是无感知，成功与否看日志页
                        LinkHub.log("← 已确认写入本机剪贴板 ${decision.text.length} 字（直接写入，回读一致）")
                        // 兜住「刚关掉又打开自动写入」的残留：旧确认模式下挂出的待确认通知必须撤掉，
                        // 否则它还能把上一段内容再写一次，盖掉刚自动写入的这段
                        if (pending != null) clearPending(ctx)
                    }

                    WriteResult.UNVERIFIED -> {
                        // ② 回读不一致：可能是被 AppOps 静默拦截，也可能只是回读被前台门挡住。
                        // 两种都当作「没确认」，交给透明页抢焦点补写 —— 绝不能记成功。
                        LinkHub.log(
                            "← 直接写入未确认（回读不可用或内容不一致；${OverlayAccess.label(ctx)}），改用透明页抢焦点补写 ${decision.text.length} 字"
                        )
                        fallbackToFocusPage(ctx, decision.text, ts)
                    }

                    WriteResult.UNAVAILABLE -> {
                        LinkHub.log("← 本机剪贴板服务不可用，${decision.text.length} 字未写入")
                        notifyRejected(ctx, "写入失败：本机剪贴板服务不可用")
                    }
                }
            }

            is ClipPolicy.Stage -> {
                pending = Pending(decision.text, decision.ts)
                LinkHub.log("← 收到对端剪贴板 ${decision.text.length} 字，已挂通知等用户确认")
                notifyPending(ctx, decision.text)
            }
        }
    }

    /**
     * 把文本写进本机剪贴板，并**回读校验**它到底有没有落进去。
     *
     * 为什么不能只看异常：`OP_WRITE_CLIPBOARD` 在部分 ROM（实测 ColorOS 17.0.0）上是
     * 「前台才放行」的 AppOps 门，后台调用会被静默拦截 —— `setPrimaryClip` 既不抛异常也不生效，
     * 只判异常就会把「压根没写进去」记成成功（上一轮的双机实测就是这么误报的）。
     *
     * 回读本身又受 `READ_CLIPBOARD` 的前台门限制（后台读到的永远是空或旧内容），所以结论分三种，
     * 只有回读内容与写入内容完全一致才敢说 [WriteResult.VERIFIED]：
     * - 有无异常都读不回一致内容 → [WriteResult.UNVERIFIED]，交给透明页补写，绝不记成功；
     * - 剪贴板服务本身拿不到 → [WriteResult.UNAVAILABLE]，直接判失败。
     */
    internal fun writeAndVerify(
        ctx: Context,
        text: String,
        sensitive: Boolean = false,
    ): WriteResult {
        val cm = ctx.getSystemService(ClipboardManager::class.java)
        if (cm == null) {
            LinkHub.log("剪贴板不可用，无法写入对端内容")
            return WriteResult.UNAVAILABLE
        }
        val err = runCatching {
            cm.setPrimaryClip(clipData(text, sensitive))
        }.exceptionOrNull()
        if (err != null) {
            LinkHub.log("写入剪贴板失败：${err.javaClass.simpleName}:${err.message}")
            return WriteResult.UNVERIFIED
        }
        val back = runCatching {
            cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()
        }.getOrNull()
        if (back == text) return WriteResult.VERIFIED
        // 回读为空有两种可能：写入被静默拦截，或读被前台门拦下 —— 日志只报事实，不臆测原因
        LinkHub.log(
            "写入后回读不一致（回读=" + (back?.let { "${it.length} 字" } ?: "空/不可读") + "），本次写入未确认"
        )
        return WriteResult.UNVERIFIED
    }

    /** [writeAndVerify] 的结论；只有 [VERIFIED] 才能对外说「已写入」。 */
    internal enum class WriteResult { VERIFIED, UNVERIFIED, UNAVAILABLE }

    /**
     * 兜底第二档：拉起透明页 [ClipApplyActivity] 抢一次焦点，以前台身份补写。
     *
     * 为什么换成前台身份就行：ColorOS 的 AppOps 判定是「进程有没有前台窗口」，与 API 无关；
     * 页面一起来，同一个 `setPrimaryClip` 就能通过。页面自带重试与回读校验，写完立刻消失。
     *
     * 同时挂一个看门狗：后台启动 Activity 可能被系统静默拦掉（不抛异常、页面也不出现），
     * 那样就永远等不到回调，必须由看门狗把内容降级成「点击写入」通知。
     */
    private fun fallbackToFocusPage(ctx: Context, text: String, ts: Long) {
        val app = ctx.applicationContext
        // 透明页与最后一档通知都从这份 pending 取内容；TTL 仍在透明页写入前再校验一次
        pending = Pending(text, ts)
        fallbackCtx = app

        ui.removeCallbacks(focusWatchdog)
        ui.postDelayed(focusWatchdog, FOCUS_TIMEOUT_MS)

        val started = runCatching {
            app.startActivity(ClipEntrances.applyIntent(app, userTap = false))
        }
        if (started.isFailure) {
            val why = started.exceptionOrNull()?.javaClass?.simpleName ?: "未知异常"
            LinkHub.log("透明页拉起失败（$why），降级为点击写入通知")
            degradeToNotice(app, "后台无法弹页补写")
        }
    }

    /**
     * 兜底第三档：自动写入确实做不到时，改挂一条「点击写入本机剪贴板」通知。
     *
     * 通知落点必须是 Activity（[ClipApplyActivity]）而不是服务：用户点这一下本身就是前台手势，
     * 页面起来后进程有前台身份，写入才能过 AppOps；原来的 `PendingIntent.getService` +
     * `ACTION_APPLY_CLIP` 在同样场景下进程仍在后台，点了也写不进去（保留该路径只为兼容历史通知）。
     */
    private fun degradeToNotice(ctx: Context, reason: String) {
        val p = pending
        if (p == null) {
            // 内容已经没了（进程重启/已被清掉），留一条通知也无从写入，直接告知未写入
            notifyRejected(ctx, "写入失败：$reason")
            return
        }
        LinkHub.log("← 剪贴板未能在后台确认写入（$reason），已挂「点击写入」通知等用户确认 ${p.text.length} 字")
        notifyPending(ctx, p.text, autoFailed = true)
    }

    /**
     * 透明页 / 通知点击后的写入：此时本进程有焦点窗口，回读才是可信的。
     *
     * TTL 与凭据过滤口径不变：这里再校验一次时效，过期照样拒写（自动与手动共用同一套判定）。
     */
    fun applyPendingInForeground(ctx: Context): Outcome {
        val p = pending
        if (p == null) {
            LinkHub.log("没有待写入的剪贴板片段（可能进程重启过）")
            cancelNotification(ctx)
            return Outcome(false, "对端剪贴板已失效，未写入")
        }
        if (!ClipGuard.isFresh(p.ts, System.currentTimeMillis(), ClipModule.ttlMs(ctx))) {
            LinkHub.log("待写入的剪贴板已过期，丢弃（对端 ${p.ts}）")
            clearPending(ctx)
            return Outcome(false, "对端剪贴板已过期，未写入")
        }
        return when (writeAndVerify(ctx, p.text)) {
            WriteResult.VERIFIED -> {
                LinkHub.log("已把对端剪贴板（${p.text.length} 字）写入本机剪贴板（回读一致）")
                Outcome(true, "已写入本机剪贴板（${p.text.length} 字）")
            }
            // 前台身份下回读仍不一致：可能焦点还没完全切过来，值得再试一两次
            WriteResult.UNVERIFIED -> Outcome(false, "写入未生效，未确认成功", retryable = true)
            WriteResult.UNAVAILABLE -> Outcome(false, "剪贴板不可用，未写入")
        }
    }

    /**
     * 透明页跑完后的收口。
     *
     * @param userTap true = 这次是用户点通知进来的。用户主动点过一次仍然失败，再挂一张
     * 「点击写入」通知就是留了个点了也没用的假入口，所以只落一条「未写入」说明；
     * 后台自动兜底失败（userTap=false）才降级成「点击写入本机剪贴板」通知，让用户自己挑时机再试。
     */
    fun onApplyFinished(ctx: Context, ok: Boolean, message: String, userTap: Boolean) {
        ui.removeCallbacks(focusWatchdog)
        val app = ctx.applicationContext
        fallbackCtx = null
        if (ok) {
            val len = pending?.text?.length ?: 0
            LinkHub.log("← 透明页补写成功：已确认写入本机剪贴板 $len 字（回读一致）")
            clearPending(app)
            return
        }
        val p = pending
        if (p == null) {
            // 过期分支已在 applyPendingInForeground 里清过 pending，通知也没必要留着
            LinkHub.log("← 透明页无待写内容（过期或进程重启），已撤掉通知")
            cancelNotification(app)
            return
        }
        if (userTap) {
            LinkHub.log("← 用户点击写入仍失败（$message），${p.text.length} 字未写入")
            clearPending(app)
            notifyRejected(app, "写入失败：$message")
            return
        }
        // 第三档：透明页也没写成功（常见于后台启动被拦），降级为可点击的写入入口
        LinkHub.log("← 透明页补写未成功（$message），降级为点击写入通知")
        degradeToNotice(app, message)
    }

    /**
     * 用户点通知后执行：把待确认片段写入本机剪贴板。
     *
     * @return false 表示没有待确认片段（例如通知已过期 / 进程被重启过）
     */
    fun applyPending(ctx: Context): Boolean {
        // 用户可能很久以后才点这张通知，点的时候再校验一次时效
        val stale = pending
        if (stale != null &&
            !ClipGuard.isFresh(stale.ts, System.currentTimeMillis(), ClipModule.ttlMs(ctx))
        ) {
            LinkHub.log("待确认的剪贴板已过期，丢弃（对端 ${stale.ts}）")
            Toast.makeText(ctx, "对端剪贴板已过期，未写入", Toast.LENGTH_SHORT).show()
            clearPending(ctx)
            return false
        }
        val p = pending
        if (p == null) {
            LinkHub.log("没有待确认的剪贴板片段（可能进程重启过）")
            cancelNotification(ctx)
            return false
        }
        val result = writeAndVerify(ctx, p.text)
        clearPending(ctx)
        return when (result) {
            WriteResult.VERIFIED -> {
                LinkHub.log("已把对端剪贴板（${p.text.length} 字）写入本机剪贴板（回读一致）")
                true
            }

            else -> {
                // 历史通知走服务入口时进程常处于后台，ColorOS 上会被前台门挡住：如实报未写入
                LinkHub.log("待确认剪贴板写入未生效：${p.text.length} 字，未确认成功")
                false
            }
        }
    }

    /** 丢掉待确认片段并撤掉通知。 */
    fun clearPending(ctx: Context) {
        pending = null
        cancelNotification(ctx)
    }

    /** 供 UI / 调试入口查询是否有待确认片段。 */
    fun hasPending(): Boolean = pending != null

    // ---------------------------------------------------------------- 通知

    private fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CH_ID) != null) return
        val ch = NotificationChannel(
            CH_ID,
            "剪贴板同步",
            // 这一条就是「操作入口」，用 HIGH 才能在面板里露头并带出 action 按钮；
            // 低优先级会被折叠成一行，用户根本看不到「写入」按钮。
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "对端发来剪贴板片段时提示，点一下才写入本机剪贴板（仅在关闭「收到即写入」后使用）"
            setShowBadge(true)
        }
        nm.createNotificationChannel(ch)
    }

    /**
     * 挂出「写入本机剪贴板」通知。
     *
     * @param autoFailed true = 后台自动写入（含透明页补写）没能确认成功，这条是兜底降级入口。
     * 后台读剪贴板会被系统拦，回读失败并不等于真的没写进去，所以文案用「未确认」而不是「未能写入」，
     * 既不能让人以为内容一定在剪贴板里，也不能把写成功的情况误报成失败。
     */
    private fun notifyPending(ctx: Context, text: String, autoFailed: Boolean = false) {
        ensureChannel(ctx)
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val preview = text.replace('\n', ' ').replace('\r', ' ').trim()
            .let { if (it.length > 60) it.take(60) + "…" else it }

        // 落点用透明页（Activity）：用户点这一下本身就是前台手势，页面起来后写入才过得了
        // ColorOS 的前台门。老的 ACTION_APPLY_CLIP 服务路径保留，只作为历史通知的兼容入口。
        val apply = ClipEntrances.applyPendingIntent(ctx, REQUEST_CODE_APPLY)

        val title = if (autoFailed) {
            "对端剪贴板已到达，未确认写入（${text.length} 字）"
        } else {
            "收到对端剪贴板（${text.length} 字）"
        }
        // 只在真的没确认时才提权限：已授权仍失败时，小米系 ROM 还有第二道门要开，
        // 其它 ROM 说明连可见身份也救不了，再让用户去点设置页只会白跑一趟。
        val granted = OverlayAccess.isGranted(ctx)
        val canGuideOverlay = autoFailed && !granted
        // 实测 HyperOS 4：悬浮窗已授权仍被拦自动弹页，要在同一权限页里再放开「后台弹出界面」
        val canGuideBackgroundStart = autoFailed && granted && OverlayAccess.isMiuiFamily()
        val body = when {
            !autoFailed -> preview
            canGuideOverlay ->
                "后台写入没能确认（系统可能拦下了）。粘贴不到就点「写入本机剪贴板」：$preview\n" +
                    "想让后台写入直接确认：点「开启后台可见」，在系统设置里允许「显示在其他应用上层」，之后后台写入与回读才判定得准。"
            canGuideBackgroundStart ->
                "后台写入没能确认（系统可能拦下了）。粘贴不到就点「写入本机剪贴板」：$preview\n" +
                    OverlayAccess.romHint()
            else -> "后台写入没能确认（系统可能拦下了）。粘贴不到就点「写入本机剪贴板」：$preview"
        }

        val builder = NotificationCompat.Builder(ctx, CH_ID)
            .setSmallIcon(R.drawable.ic_content_copy)
            .setContentTitle(title)
            .setContentText(
                if (canGuideOverlay || canGuideBackgroundStart) {
                    "后台写入未确认，可点「写入本机剪贴板」或打开权限设置"
                } else {
                    body
                },
            )
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(apply)
            .addAction(0, "写入本机剪贴板", apply)
        if (canGuideOverlay) {
            // 落点必须是系统设置页（Activity）：用户点这一下本身就是前台手势才跳得出去
            builder.addAction(0, "开启后台可见", OverlayAccess.settingsPendingIntent(ctx))
        } else if (canGuideBackgroundStart) {
            // 同一页里既有悬浮窗也有「后台弹出界面」，两个开关一次开完
            builder.addAction(0, "允许后台弹出界面", OverlayAccess.backgroundStartPendingIntent(ctx))
        }
        val n = builder.build()

        runCatching { nm.notify(NOTIF_ID, n) }.onFailure {
            // 没授通知权限时系统直接丢，这里只留痕，不影响链路
            LinkHub.log("剪贴板通知发送失败（可能未授予通知权限）：${it.message}")
        }
    }

    private fun cancelNotification(ctx: Context) {
        runCatching {
            ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID)
        }
    }

    // ------------------------------------------------------------ 拒收提示通知

    /**
     * 拒收提示的独立渠道。
     *
     * 不复用 [CH_ID]：那条是 HIGH 优先级、带「写入本机剪贴板」按钮的操作通知；
     * 拒收只说明「这次没写进来」，既没有可点的动作，也不该以横幅弹出来打扰。
     */
    private fun ensureRejectChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CH_ID_REJECT) != null) return
        val ch = NotificationChannel(
            CH_ID_REJECT,
            "剪贴板未写入提示",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "凭据拦截、时间戳过期或写入失败时告知本次内容未进剪贴板"
            setShowBadge(false)
        }
        nm.createNotificationChannel(ch)
    }

    /**
     * 告知本次对端内容没有写入剪贴板。
     *
     * 只做告知：不带 contentIntent 的写入动作，也不写 pending —— 拒收的内容不能在
     * 通知栏留下任何一个「再点一下就能写进去」的入口。
     */
    private fun notifyRejected(ctx: Context, reason: String) {
        ensureRejectChannel(ctx)
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val n = NotificationCompat.Builder(ctx, CH_ID_REJECT)
            .setSmallIcon(R.drawable.ic_content_copy)
            .setContentTitle("对端剪贴板未写入")
            .setContentText(reason)
            .setStyle(NotificationCompat.BigTextStyle().bigText(reason))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build()
        runCatching { nm.notify(NOTIF_ID_REJECT, n) }.onFailure {
            LinkHub.log("拒收提示通知发送失败（可能未授予通知权限）：${it.message}")
        }
    }

    /**
     * 带剪贴板变更监听的写入校验。
     *
     * 后台读剪贴板会被系统拦（Android 10+ 只允许默认输入法或前台应用读取），
     * 所以后台写入后回读为空并不等于没写进去；这里额外监听一次
     * OnPrimaryClipChanged，系统真的接收了这次写入才会回调。
     */
    internal fun writeObserved(
        ctx: Context,
        text: String,
        sensitive: Boolean = false,
    ): WriteResult {
        val cm = ctx.getSystemService(ClipboardManager::class.java) ?: return WriteResult.UNAVAILABLE
        // 可见身份决定这次判定能有多可信：已授权「显示在其他应用上层」时进程带可见窗口，
        // 系统的 AppOps 门（op=30 写 / op=29 读）才可能放行，回读也才有内容可比对。
        // 未授权就照旧：不去推断「大概写进去了」，只报事实。
        val visible = OverlayAccess.isGranted(ctx)
        val latch = java.util.concurrent.CountDownLatch(1)
        val listener = ClipboardManager.OnPrimaryClipChangedListener { latch.countDown() }
        runCatching { cm.addPrimaryClipChangedListener(listener) }
        val err = runCatching { cm.setPrimaryClip(clipData(text, sensitive)) }.exceptionOrNull()
        val windowMs = if (visible) OBSERVE_VISIBLE_MS else OBSERVE_BLOCKED_MS
        var changed = runCatching {
            latch.await(windowMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        }.getOrDefault(false)
        var back = readClipBack(ctx, cm)
        // 已授权却没对上：系统的落盘与回调可能比这次比对慢一拍，再给一个短窗口重比一次。
        // 只放宽等待时间，不放宽判定口径 —— 仍然要回读一致或收到系统回调才算写入。
        if (visible && !changed && back != text) {
            changed = runCatching {
                latch.await(OBSERVE_EXTRA_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
            }.getOrDefault(false)
            back = readClipBack(ctx, cm)
        }
        runCatching { cm.removePrimaryClipChangedListener(listener) }
        if (err != null) {
            LinkHub.log("写入剪贴板失败：${err.javaClass.simpleName}:${err.message}（${OverlayAccess.label(ctx)}）")
            return WriteResult.UNVERIFIED
        }
        if (back == text) {
            LinkHub.log("← 已写入本机剪贴板 ${text.length} 字（回读一致；${OverlayAccess.label(ctx)}）")
            return WriteResult.VERIFIED
        }
        if (changed) {
            LinkHub.log(
                "← 已写入本机剪贴板 ${text.length} 字（收到系统变更回调；回读${if (visible) "受限" else "为空"}，不比对内容；${OverlayAccess.label(ctx)}）"
            )
            return WriteResult.VERIFIED
        }
        LinkHub.log(
            "写入后既未收到剪贴板变更回调、回读也不一致（回读=${back?.length ?: 0} 字，${OverlayAccess.label(ctx)}），本次写入未确认"
        )
        return WriteResult.UNVERIFIED
    }

    /** 回读本机剪贴板纯文本；读不到（系统拦读 / 非文本）一律返回 null，不拿旧内容冒充本次结果。 */
    private fun readClipBack(ctx: Context, cm: ClipboardManager): String? =
        runCatching { cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString() }.getOrNull()

    /**
     * 构造写入剪贴板的 [ClipData]。
     *
     * [sensitive] = true 时打上系统「敏感内容」标记（Android 13+ 的 `EXTRA_IS_SENSITIVE`）：
     * 系统剪贴板浮层不预览内容，输入法也不会把它收进剪贴板历史。
     * 验证码这类一次性凭据用它，避免在预览 / 输入法历史里被顺手留下来。
     * 常量在编译期内联、`ClipDescription.extras` 从 API 24 起可用（minSdk 26），低版本系统忽略未知键。
     */
    private fun clipData(text: String, sensitive: Boolean): ClipData {
        val clip = ClipData.newPlainText(CLIP_LABEL, text)
        if (sensitive) {
            runCatching {
                val extras = PersistableBundle()
                extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                clip.description.extras = extras
            }
        }
        return clip
    }
}
