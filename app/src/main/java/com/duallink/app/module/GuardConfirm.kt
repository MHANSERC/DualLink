package com.duallink.app.module

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import com.duallink.app.MainActivity
import com.duallink.proto.Paths
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.UUID

/**
 * 敏感操作对端确认（2026-12-23）。
 *
 * 需要确认的操作：
 * - 关闭「找手机」模块（`builtin_find`）；
 * - 关闭「防丢报警」模块（`builtin_lost`），或修改防丢报警的设置项。
 *
 * 流程：
 * 1. 发起端调用 [requestDisable] / [requestLostSetting]，经 `/guard/req` 把请求发给对端；
 *    本地不立即生效，[pending] 供界面显示「等待对端确认…」；
 * 2. 对端收到后弹一条高优先级通知（带「允许 / 拒绝」按钮，锁屏与后台也能看到）；
 * 3. 对端点按钮后经 `/guard/resp` 回复；发起端只有在 `approve=true` 时才执行落盘动作；
 *    拒绝、超时（[CONFIRM_TIMEOUT_MS]）或链路断开都不做任何修改（默认拒绝）。
 *
 * 协议路径走宿主静态路由（[Paths.GUARD_REQ] / [Paths.GUARD_RESP]），不受模块启停影响：
 * 万一防丢模块本身已停用，也要能把它重新改回来。
 */
object GuardConfirm {

    private const val TAG = "DualLink-Guard"

    /** 等待对端确认的最长时间；超时按「未确认」处理，不做任何修改。 */
    const val CONFIRM_TIMEOUT_MS = 60_000L

    /** 确认通知渠道（高重要级，带提示音/震动，锁屏也显示内容）。 */
    const val CHANNEL_ID = "duallink_guard_confirm_v1"

    private const val NOTIF_TAG = "duallink:guard_confirm"
    private const val NOTIF_ID = 0x1921

    const val ACTION_ALLOW = "com.duallink.app.action.GUARD_ALLOW"
    const val ACTION_DENY = "com.duallink.app.action.GUARD_DENY"
    const val EXTRA_REQUEST_ID = "guard_request_id"

    private const val MAX_INCOMING = 8
    private const val MAX_HANDLED = 32

    /** 发起端当前等待对端确认的请求（全局同时只允许一个，界面用来显示等待状态）。 */
    data class Pending(
        val id: String,
        val moduleId: String,
        val op: String,
        val key: String,
        val value: String,
        val summary: String,
    )

    private data class Incoming(val request: GuardCodec.Request, val summary: String)

    private val main = Handler(Looper.getMainLooper())

    private val _pending = MutableStateFlow<Pending?>(null)
    val pending: StateFlow<Pending?> = _pending

    /** 接收端当前待确认的请求：供应用内弹窗（前台时）使用，与通知按钮二选一均可确认。 */
    data class IncomingUi(val id: String, val summary: String)

    private val _incomingUi = MutableStateFlow<IncomingUi?>(null)
    val incomingUi: StateFlow<IncomingUi?> = _incomingUi

    private var pendingApprove: (() -> Unit)? = null
    private var pendingCallback: ((Boolean, String) -> Unit)? = null
    private var pendingTimeout: Runnable? = null

    private val lock = Any()
    private val incoming = LinkedHashMap<String, Incoming>()
    private val handledIds = LinkedHashSet<String>()

    // ---------------------------------------------------------------- 发起端

    /**
     * 请求对端允许关闭 [moduleId]（仅对找手机 / 防丢报警生效）。
     * 返回 true 表示请求已发出；false 时 [onResult] 会给出失败原因。
     */
    fun requestDisable(
        ctx: Context,
        moduleId: String,
        onResult: (Boolean, String) -> Unit = { _, _ -> },
    ): Boolean {
        val module = ModuleRegistry.find(moduleId)
            ?: run { onResult(false, "模块不存在：$moduleId"); return false }
        return request(
            ctx = ctx,
            moduleId = moduleId,
            op = GuardPolicy.OP_DISABLE,
            key = "",
            value = "",
            summary = "关闭「${module.name}」模块",
            approve = { ModuleRegistry.setEnabled(ctx.applicationContext, moduleId, false) },
            onResult = onResult,
        )
    }

    /**
     * 请求对端允许修改防丢报警的某个设置项。
     * 对端允许后才写入并触发模块的 `onSettingChanged`。
     */
    fun requestLostSetting(
        ctx: Context,
        key: String,
        value: String,
        onResult: (Boolean, String) -> Unit = { _, _ -> },
    ): Boolean {
        val module = ModuleRegistry.find(GuardPolicy.MODULE_LOST)
            ?: run { onResult(false, "防丢报警模块不存在"); return false }
        val st = module.settings.firstOrNull { it.key == key }
            ?: run { onResult(false, "未知设置项：$key"); return false }
        return request(
            ctx = ctx,
            moduleId = GuardPolicy.MODULE_LOST,
            op = GuardPolicy.OP_SETTING,
            key = key,
            value = value,
            summary = "把「${module.name}」的「${st.title}」改为「${GuardCodec.displayValue(st.type, value)}」",
            approve = {
                val app = ctx.applicationContext
                if (ModuleSettings.write(app, module, key, value)) {
                    ModuleRegistry.notifySettingChanged(app, module, key, value)
                }
            },
            onResult = onResult,
        )
    }

    private fun request(
        ctx: Context,
        moduleId: String,
        op: String,
        key: String,
        value: String,
        summary: String,
        approve: () -> Unit,
        onResult: (Boolean, String) -> Unit,
    ): Boolean {
        val app = ctx.applicationContext
        val host = ModuleRegistry.hostOrNull()
        if (host == null) {
            onResult(false, "宿主未就绪，稍后再试")
            return false
        }
        if (!host.isConnected) {
            onResult(false, "需要先连接对端，由对端确认后才能操作")
            return false
        }
        if (_pending.value != null) {
            onResult(false, "已有待对端确认的操作，请等对端处理完再试")
            return false
        }
        val id = UUID.randomUUID().toString()
        val p = Pending(id, moduleId, op, key, value, summary)
        pendingApprove = approve
        pendingCallback = onResult
        _pending.value = p
        val body = GuardCodec.encodeRequest(
            GuardCodec.Request(id = id, moduleId = moduleId, op = op, key = key, value = value, ts = System.currentTimeMillis())
        )
        host.send(Paths.GUARD_REQ, body.toByteArray(Charsets.UTF_8))
        host.log("🔐 → 向对端发送确认请求[$id]：$summary（等待对端允许）")

        val timeout = Runnable {
            if (_pending.value?.id == id) {
                val cb = pendingCallback
                clearPending()
                host.log("🔐 对端确认超时：$summary（未做修改）")
                cb?.invoke(false, "对端未确认（超时），未做修改")
            }
        }
        pendingTimeout = timeout
        main.postDelayed(timeout, CONFIRM_TIMEOUT_MS)
        return true
    }

    /** 处理对端回复（由 LinkHub 在 `/guard/resp` 路由里调用，可能不在主线程）。 */
    fun onResponse(body: String) {
        val resp = GuardCodec.parseResponse(body)
        if (resp == null) {
            ModuleRegistry.hostOrNull()?.log("确认应答解析失败，已忽略")
            return
        }
        main.post {
            val cur = _pending.value
            if (cur == null || cur.id != resp.id) {
                ModuleRegistry.hostOrNull()?.log("收到过期或未知的确认应答，已忽略")
                return@post
            }
            val approveAction = pendingApprove
            val cb = pendingCallback
            clearPending()
            val host = ModuleRegistry.hostOrNull()
            if (resp.approve) {
                host?.log("🔐 对端已允许：${cur.summary}")
                val err = runCatching { approveAction?.invoke() }.exceptionOrNull()
                if (err != null) {
                    host?.log("应用已确认操作失败：${err.javaClass.simpleName}: ${err.message}")
                    cb?.invoke(false, "对端已允许，但本机应用失败：${err.message}")
                } else {
                    cb?.invoke(true, "对端已确认，修改已生效")
                }
            } else {
                host?.log("🔐 对端拒绝了：${cur.summary}")
                cb?.invoke(false, "对端拒绝了本次操作")
            }
        }
    }

    /** 链路状态变化（由 LinkHub.setState 调用）：断开时立刻结束等待，不必等超时。 */
    fun onLinkStateChanged(connected: Boolean) {
        if (connected) return
        main.post {
            val cur = _pending.value ?: return@post
            val cb = pendingCallback
            clearPending()
            ModuleRegistry.hostOrNull()?.log("🔐 链路已断开，确认请求作废：${cur.summary}")
            cb?.invoke(false, "链路已断开，未获对端确认，未做修改")
        }
    }

    private fun clearPending() {
        pendingTimeout?.let { main.removeCallbacks(it) }
        pendingTimeout = null
        pendingApprove = null
        pendingCallback = null
        _pending.value = null
    }

    // ---------------------------------------------------------------- 对端（被请求方）

    /** 处理对端发来的确认请求（由 LinkHub `/guard/req` 路由调用）。 */
    fun onRequest(body: String) {
        val host = ModuleRegistry.hostOrNull()
        val req = GuardCodec.parseRequest(body)
        if (req == null) {
            host?.log("确认请求解析失败，已忽略")
            return
        }
        val ctx = host?.context
        if (host == null || ctx == null) return
        val summary = describeRequest(req)
        if (summary == null) {
            host.log("未知或不合法的确认请求（${req.moduleId}/${req.op}），已忽略")
            return
        }
        synchronized(lock) {
            if (req.id in handledIds) {
                host.log("重复的确认请求（${req.id.take(8)}），已忽略")
                return
            }
            handledIds.add(req.id)
            while (handledIds.size > MAX_HANDLED) handledIds.remove(handledIds.first())
            incoming[req.id] = Incoming(req, summary)
            while (incoming.size > MAX_INCOMING) incoming.remove(incoming.keys.first())
        }
        host.log("🔐 ← 收到对端确认请求[$req.id]：$summary（等待本机允许 / 拒绝）")
        _incomingUi.value = IncomingUi(req.id, summary)
        postConfirmNotification(ctx, req.id, summary)
        // 超时后把应用内弹窗也撤掉，避免过期的确认框一直挂在屏幕上
        main.postDelayed({
            if (_incomingUi.value?.id == req.id) _incomingUi.value = null
            synchronized(lock) { incoming.remove(req.id) }
        }, CONFIRM_TIMEOUT_MS)
    }

    /** 把请求翻译成用户看得懂的一句话；模块 / 操作不认识时返回 null（丢弃）。 */
    private fun describeRequest(req: GuardCodec.Request): String? = when (req.moduleId) {
        GuardPolicy.MODULE_FIND -> when (req.op) {
            GuardPolicy.OP_DISABLE -> "关闭它那边的「找手机」模块"
            else -> null
        }
        GuardPolicy.MODULE_LOST -> when (req.op) {
            GuardPolicy.OP_DISABLE -> "关闭它那边的「防丢报警」模块"
            GuardPolicy.OP_SETTING -> {
                val module = ModuleRegistry.find(GuardPolicy.MODULE_LOST)
                val st = module?.settings?.firstOrNull { it.key == req.key }
                if (st == null || req.value.isBlank()) null
                else "把「${module.name}」的「${st.title}」改为「${GuardCodec.displayValue(st.type, req.value)}」"
            }
            else -> null
        }
        else -> null
    }

    /** 处理本机用户点了通知里的「允许 / 拒绝」。 */
    fun respond(ctx: Context, requestId: String, approve: Boolean) {
        val inc = synchronized(lock) { incoming.remove(requestId) }
        cancelNotification(ctx)
        if (_incomingUi.value?.id == requestId) _incomingUi.value = null
        val host = ModuleRegistry.hostOrNull()
        if (inc == null) return
        if (host == null || !host.isConnected) {
            host?.log("🔐 链路已断开，无法回复确认请求：${inc.summary}")
            return
        }
        host.send(
            Paths.GUARD_RESP,
            GuardCodec.encodeResponse(requestId, approve).toByteArray(Charsets.UTF_8),
        )
        host.log("🔐 ${if (approve) "已允许" else "已拒绝"}对端请求：${inc.summary}")
    }

    private fun canPost(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val ch = NotificationChannel(
            CHANNEL_ID,
            "对端操作确认",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "对端请求关闭找手机/防丢报警或修改防丢设置时，在这里确认"
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(ch)
    }

    private fun postConfirmNotification(ctx: Context, requestId: String, summary: String) {
        val host = ModuleRegistry.hostOrNull()
        if (!canPost(ctx)) {
            host?.log("⚠️ 未授予通知权限，看不到对端确认请求（$summary），无法确认")
            synchronized(lock) { incoming.remove(requestId) }
            return
        }
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        ensureChannel(ctx)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val allowIntent = Intent(ctx, GuardConfirmReceiver::class.java)
            .setAction(ACTION_ALLOW)
            .putExtra(EXTRA_REQUEST_ID, requestId)
        val denyIntent = Intent(ctx, GuardConfirmReceiver::class.java)
            .setAction(ACTION_DENY)
            .putExtra(EXTRA_REQUEST_ID, requestId)
        val allowPi = PendingIntent.getBroadcast(ctx, NOTIF_ID, allowIntent, flags)
        val denyPi = PendingIntent.getBroadcast(ctx, NOTIF_ID, denyIntent, flags)
        val openPi = PendingIntent.getActivity(
            ctx,
            NOTIF_ID,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            flags,
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_warning)
            .setContentTitle("对端请求确认")
            .setContentText("对端请求$summary，是否允许？")
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("对端请求$summary，是否允许？\n允许后对端才会生效；拒绝则对端保持原样。")
            )
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(false)
            .setOngoing(true)
            .setOnlyAlertOnce(false)
            .setTimeoutAfter(CONFIRM_TIMEOUT_MS)
            .setContentIntent(openPi)
            .addAction(0, "允许", allowPi)
            .addAction(0, "拒绝", denyPi)
            .build()
        runCatching { nm.notify(NOTIF_TAG, NOTIF_ID, n) }
            .onFailure { Log.w(TAG, "post confirm notification failed: ${it.message}") }
    }

    private fun cancelNotification(ctx: Context) {
        runCatching {
            ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_TAG, NOTIF_ID)
        }
    }
}

/**
 * 对端确认通知里「允许 / 拒绝」按钮的落点。
 * exported=false + 显式 PendingIntent，第三方无法伪造确认或拒绝。
 */
class GuardConfirmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(GuardConfirm.EXTRA_REQUEST_ID) ?: return
        when (intent.action) {
            GuardConfirm.ACTION_ALLOW -> GuardConfirm.respond(context, id, approve = true)
            GuardConfirm.ACTION_DENY -> GuardConfirm.respond(context, id, approve = false)
        }
    }
}
