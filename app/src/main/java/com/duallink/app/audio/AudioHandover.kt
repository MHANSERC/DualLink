package com.duallink.app.audio

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.duallink.app.MainActivity
import com.duallink.app.link.LinkHub
import com.duallink.app.m0.hasBtPermissions
import com.duallink.app.module.ModuleRegistry
import com.duallink.app.module.builtin.AudioModule
import com.duallink.proto.Paths
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.UUID

/**
 * 蓝牙耳机流转 · 手动一键流转控制器（2026-12-27）。
 *
 * 【做什么】
 * 主力机（当前连着耳机）点一下「把「X」切到对端」：对端弹确认 → 对端允许 → 主力机断开
 * 该耳机的 A2DP + HFP → 对端主动 connect A2DP → 回执结果；期间主力机监听耳机自动回连
 * 并顶回（窗口与次数有上限）；失败则主力机回滚重连，尽量不让用户没声音。
 *
 * 【前置（两机缺一不可）】
 * 1. 耳机已分别与两台手机完成系统蓝牙配对（系统蓝牙页里那个配对），本模块不负责配对；
 * 2. 两端都启用本模块且打开「允许耳机流转」开关（默认关）；
 * 3. 两机 DualLink 链路已连接；发起端耳机当前 A2DP 已连在发起端。
 *
 * 【协议（宿主静态路由，不受模块启停影响）】
 * - `/audio/handover/req`    S→D  {"id","mac","name","ts"}
 * - `/audio/handover/ack`    D→S  {"id","accept","reason"}
 * - `/audio/handover/go`     S→D  {"id"}
 * - `/audio/handover/result` D→S  {"id","ok","reason"}
 * 详见 [AudioHandoverCodec]；帧体只含「耳机标识 + 短原因码」，不传可执行内容，MAC 不落日志。
 *
 * 【状态机（发起端 S）】
 * WAIT_ACK →（对端允许）RELEASING_A2DP → RELEASING_HFP → GUARD（发 GO、等对端回执、顶回回连）
 *   → 成功结束 / 失败回滚（重新 A2DP.connect 连回本机）。
 * 【状态机（接管端 D）】
 * WAIT_CONFIRM（弹应用内弹窗 + 高优先级通知）→（允许）WAIT_GO → CONNECTING（反射 connect，
 *   以 A2DP STATE_CONNECTED 广播为准）→ 发 result → 结束。
 *
 * 【线程模型】
 * 所有状态与定时器都在主线程：帧回调（链路线程）入口一律先 `main.post`，
 * 广播接收器与代理回调本来就在主线程。这样无需加锁，也避免状态被两线程交叉改写。
 */
object AudioHandover {

    private const val TAG = "DualLink-Audio"

    // ---------------------------------------------------------------- 超时与窗口

    /** S 发出请求后等对端用户确认的最长时间（对端确认超时 30s，这里多留余量）。 */
    const val ACK_TIMEOUT_MS: Long = 20_000L

    /** D 收到请求后等本机用户点允许 / 拒绝的最长时间；超时按拒绝处理并回执。 */
    const val CONFIRM_TIMEOUT_MS: Long = 30_000L

    /** D 已允许后等 S 发 GO（S 断开耳机）的最长时间。 */
    const val GO_TIMEOUT_MS: Long = 10_000L

    /** 释放阶段单步（断 A2DP / 断 HFP）等待状态变化的最长时间。 */
    const val RELEASE_STEP_TIMEOUT_MS: Long = 3_000L

    /** HFP 断开后留给 ACL 释放的稳定等待（实测 ACL 在 HFP 断开后约 0.2s 释放）。 */
    const val RELEASE_SETTLE_MS: Long = 350L

    /** S 发出 GO 后等 D 接管结果的最长时间。 */
    const val RESULT_TIMEOUT_MS: Long = 10_000L

    /** D 调 connect 后等 A2DP STATE_CONNECTED 广播的最长时间。 */
    const val CONNECT_TIMEOUT_MS: Long = 8_000L

    /** 回滚 / 接管后的状态回读延迟（仅用于日志与提示，不阻塞流程）。 */
    private const val READBACK_MS: Long = 2_500L

    // ---------------------------------------------------------------- 确认通知

    const val CHANNEL_ID = "duallink_audio_handover_v1"
    private const val NOTIF_TAG = "duallink:audio_handover"
    private const val NOTIF_ID = 0x1922

    const val ACTION_ALLOW = "com.duallink.app.action.AUDIO_HANDOVER_ALLOW"
    const val ACTION_DENY = "com.duallink.app.action.AUDIO_HANDOVER_DENY"
    const val EXTRA_REQUEST_ID = "audio_handover_id"

    private enum class Role { SOURCE, TARGET }

    private enum class Phase {
        IDLE,
        /** S：已发请求 / 拉取后已允许，等对端 ack（仅「切到对端」直发时进入；拉取方用 WAIT_PULL_ACK）。 */
        WAIT_ACK,
        /** 接入方（拉取发起端）：已发 pull 请求，等持有方 ack。 */
        WAIT_PULL_ACK,
        /** S：已请求断 A2DP，等断开广播 / 回读。 */
        RELEASING_A2DP,
        /** S：已请求断 HFP，等断开广播 / 回读。 */
        RELEASING_HFP,
        /** S：已发 GO，等对端回执；同时顶回耳机自动回连。 */
        GUARD,

        /** 主动确认中：D 收到接管请求（pull=false，本机接入），或持有方收到拉取请求（pull=true，本机释放）。 */
        WAIT_CONFIRM,
        /** D：已发允许，等 S 释放耳机发 GO。 */
        WAIT_GO,
        /** D：已发 connect，等 A2DP STATE_CONNECTED。 */
        CONNECTING,
    }

    /** 卡片上显示的一行状态（busy=true 时禁用发起按钮）。 */
    data class Status(val busy: Boolean = false, val text: String = "", val error: Boolean = false)

    /**
     * 待确认请求（前台时由 MainActivity 弹 AlertDialog）。
     * [pull] = true 表示对端请求把本机耳机拉过去（本机是持有方，允许后本机断开、对端连接）；
     * false 表示对端请求把它的耳机切到本机（本机是接入方）。
     */
    data class Incoming(
        val id: String,
        val name: String,
        val maskedMac: String,
        val pull: Boolean = false,
    )

    /** 对端上报的「已连接耳机」（来自 `/audio/state`，用于主页音乐控制卡片显示「拉到本机」）。 */
    data class PeerEarphone(val address: String, val name: String)

    private val main: Handler by lazy { Handler(Looper.getMainLooper()) }

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status

    private val _incoming = MutableStateFlow<Incoming?>(null)
    val incoming: StateFlow<Incoming?> = _incoming

    /** 对端当前 A2DP 已连接的耳机（对端经 `/audio/state` 同步；断链 / 策略关闭时清空）。 */
    private val _peerEarphones = MutableStateFlow<List<PeerEarphone>>(emptyList())
    val peerEarphones: StateFlow<List<PeerEarphone>> = _peerEarphones

    // 以下字段只在主线程读写
    private var flowId: String? = null
    private var role: Role? = null
    private var phase: Phase = Phase.IDLE
    private var mac: String = ""
    private var deviceName: String = ""
    private var startedAt: Long = 0L
    private var connectStartedAt: Long = 0L
    private var released: Boolean = false
    private var guardAttempts: Int = 0
    private var lastInterceptAt: Long = 0L
    private var goSentAt: Long = 0L
    private var pendingTimeout: Runnable? = null
    private var watchRegistered: Boolean = false

    /** 已连耳机状态同步（`/audio/state`）：独立于流转流程的监听与去重签名。 */
    private var stateWatchRegistered: Boolean = false
    private var lastLocalStateSig: String = "\u0000"

    // ---------------------------------------------------------------- 小工具

    private fun host() = ModuleRegistry.hostOrNull()

    private fun ctx(): Context? = host()?.context?.applicationContext

    private fun log(msg: String) {
        LinkHub.log(msg)
    }

    private fun masked(mac: String): String =
        if (AudioHandoverCodec.isValidMac(mac)) LinkHub.maskedMac(AudioHandoverCodec.normalizeMac(mac))
        else "无效地址"

    private fun stateText(state: Int): String = when (state) {
        BluetoothProfile.STATE_DISCONNECTED -> "未连接"
        BluetoothProfile.STATE_CONNECTING -> "连接中"
        BluetoothProfile.STATE_CONNECTED -> "已连接"
        BluetoothProfile.STATE_DISCONNECTING -> "断开中"
        else -> "未知($state)"
    }

    private fun setStatus(text: String, error: Boolean = false) {
        _status.value = Status(busy = flowId != null, text = text, error = error)
    }

    private fun cancelTimeout() {
        pendingTimeout?.let { main.removeCallbacks(it) }
        pendingTimeout = null
    }

    /** 单一定时器：设置新定时器会取消旧的（所有阶段互斥使用）。 */
    private fun setTimeout(ms: Long, action: () -> Unit) {
        cancelTimeout()
        val r = Runnable {
            pendingTimeout = null
            action()
        }
        pendingTimeout = r
        main.postDelayed(r, ms)
    }

    private fun send(path: String, body: String) {
        val h = host() ?: return
        h.send(path, body.toByteArray(Charsets.UTF_8))
    }

    private fun sendReq(id: String, mac: String, name: String) {
        send(
            Paths.AUDIO_HANDOVER_REQ,
            AudioHandoverCodec.encodeReq(AudioHandoverCodec.Req(id, mac, name, System.currentTimeMillis()))
        )
    }

    private fun sendPull(id: String, mac: String, name: String) {
        send(
            Paths.AUDIO_HANDOVER_PULL,
            AudioHandoverCodec.encodeReq(AudioHandoverCodec.Req(id, mac, name, System.currentTimeMillis()))
        )
    }

    private fun sendAck(id: String, accept: Boolean, reason: String) {
        send(Paths.AUDIO_HANDOVER_ACK, AudioHandoverCodec.encodeAck(AudioHandoverCodec.Ack(id, accept, reason)))
    }

    private fun sendGo(id: String) {
        send(Paths.AUDIO_HANDOVER_GO, AudioHandoverCodec.encodeGo(AudioHandoverCodec.Go(id)))
    }

    private fun sendResult(id: String, ok: Boolean, reason: String) {
        send(Paths.AUDIO_HANDOVER_RESULT, AudioHandoverCodec.encodeResult(AudioHandoverCodec.Result(id, ok, reason)))
    }

    // ---------------------------------------------------------------- 广播监听（A2DP / HFP / ACL）

    private val flowReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            val id = flowId ?: return
            val r = role ?: return
            @Suppress("DEPRECATION")
            val dev = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
            val addr = runCatching { dev?.address }.getOrNull()?.uppercase() ?: return
            if (addr != mac) return
            when (action) {
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED -> {
                    val st = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, AudioBridge.STATE_UNAVAILABLE)
                    val prev = intent.getIntExtra(BluetoothProfile.EXTRA_PREVIOUS_STATE, AudioBridge.STATE_UNAVAILABLE)
                    onA2dpChanged(id, r, prev, st)
                }
                BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED -> {
                    val st = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, AudioBridge.STATE_UNAVAILABLE)
                    val prev = intent.getIntExtra(BluetoothProfile.EXTRA_PREVIOUS_STATE, AudioBridge.STATE_UNAVAILABLE)
                    onHfpChanged(id, r, prev, st)
                }
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    log("🎧 ${roleLabel(r)}：耳机 ACL 已连接")
                    if (r == Role.SOURCE && phase == Phase.GUARD) maybeIntercept(id)
                }
            }
        }
    }

    private fun roleLabel(r: Role): String = if (r == Role.SOURCE) "发起端" else "接管端"

    private fun registerWatch() {
        if (watchRegistered) return
        val app = ctx() ?: return
        val f = IntentFilter().apply {
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
        }
        val ok = runCatching {
            ContextCompat.registerReceiver(app, flowReceiver, f, ContextCompat.RECEIVER_EXPORTED)
        }.isSuccess
        watchRegistered = ok
        if (!ok) log("🎧 注册流转广播监听失败（将只能依靠回读判状态）")
    }

    private fun unregisterWatch() {
        if (!watchRegistered) return
        watchRegistered = false
        runCatching { ctx()?.unregisterReceiver(flowReceiver) }
    }

    // ---------------------------------------------------------------- 已连耳机状态同步（/audio/state）

    /**
     * 本机 A2DP 已连接耳机变化时同步给对端（只关心终态：已连接 / 未连接，中间态忽略避免抖动刷帧）。
     * 仅在「链路已连接 + 耳机流转可用（模块启用且开关打开）」时注册，与流转流程的 flowReceiver 相互独立。
     */
    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            if (action != BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED &&
                action != BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED
            ) return
            val st = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, AudioBridge.STATE_UNAVAILABLE)
            if (st != BluetoothProfile.STATE_CONNECTED && st != BluetoothProfile.STATE_DISCONNECTED) return
            main.post { ctx()?.let { pushLocalAudioState(it) } }
        }
    }

    private fun registerStateWatch() {
        if (stateWatchRegistered) return
        val app = ctx() ?: return
        val f = IntentFilter().apply {
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
        }
        stateWatchRegistered = runCatching {
            ContextCompat.registerReceiver(app, stateReceiver, f, ContextCompat.RECEIVER_EXPORTED)
        }.isSuccess
    }

    private fun unregisterStateWatch() {
        if (!stateWatchRegistered) return
        stateWatchRegistered = false
        runCatching { ctx()?.unregisterReceiver(stateReceiver) }
    }

    private fun localConnectedList(app: Context): List<Pair<String, String>> =
        AudioBridge.bondedAudioDevices(app)
            .filter { it.a2dpState == BluetoothProfile.STATE_CONNECTED }
            .map { AudioHandoverCodec.normalizeMac(it.address) to it.name.trim().ifBlank { "蓝牙耳机" } }

    /** 把「本机当前已连耳机」同步给对端；[reply] 标记应答帧（对端收到后不再回来，避免循环）。 */
    private fun pushLocalAudioState(app: Context, force: Boolean = false, reply: Boolean = false) {
        val h = host() ?: return
        if (!h.isConnected) return
        if (!AudioBridge.proxiesReady()) {
            // 代理还没就绪时读到的连接态全是「未就绪」，不能拿这个当「没有耳机」发给对端
            AudioBridge.connectProxies(app)
            scheduleStatePush()
            return
        }
        val items = if (AudioModule.canHandover(app)) localConnectedList(app) else emptyList()
        val sig = items.joinToString(";") { it.first + "|" + it.second }
        if (!force && sig == lastLocalStateSig) return
        lastLocalStateSig = sig
        send(Paths.AUDIO_STATE, AudioHandoverCodec.encodeState(items, reply))
        log(
            "🎧 → 同步本机已连耳机：" +
                if (items.isEmpty()) "（无）"
                else items.joinToString("、") { "${it.second}（${masked(it.first)}）" }
        )
    }

    /** 链路刚连上 / 开关刚打开时：等蓝牙代理就绪后补发一次本机已连耳机（带重试上限）。 */
    private fun scheduleStatePush(retry: Int = 0) {
        main.postDelayed({
            val app = ctx() ?: return@postDelayed
            val h = host() ?: return@postDelayed
            if (!h.isConnected || !AudioModule.canHandover(app)) return@postDelayed
            if (!AudioBridge.proxiesReady()) {
                AudioBridge.connectProxies(app)
                if (retry < 6) scheduleStatePush(retry + 1)
                return@postDelayed
            }
            pushLocalAudioState(app, force = true)
        }, if (retry == 0) 400L else 500L)
    }

    private fun onLinkUp() {
        val app = ctx() ?: return
        _peerEarphones.value = emptyList()
        lastLocalStateSig = "\u0000"
        if (!AudioModule.canHandover(app)) return
        registerStateWatch()
        scheduleStatePush()
    }

    // ---------------------------------------------------------------- 公共入口（发起端 UI / 两端帧路由）

    /** 发起「把 [address] 耳机切到对端」。所有校验失败都写进状态与日志，不抛异常。 */
    fun startHandover(ctx: Context, address: String) {
        val app = ctx.applicationContext
        main.post {
            when (val err = checkStart(app, address)) {
                null -> Unit
                else -> {
                    log("🎧 无法发起耳机流转：$err")
                    setStatus(err, error = true)
                    return@post
                }
            }
            val name = AudioBridge.localDeviceName(app, address) ?: "蓝牙耳机"
            val id = UUID.randomUUID().toString()
            flowId = id
            role = Role.SOURCE
            phase = Phase.WAIT_ACK
            mac = AudioHandoverCodec.normalizeMac(address)
            deviceName = name
            startedAt = System.currentTimeMillis()
            released = false
            guardAttempts = 0
            lastInterceptAt = 0L
            registerWatch()
            setStatus("已请求对端接管「$name」，等待对端确认…")
            log("🎧 → 请求对端接管耳机「$name」（${masked(mac)}），等待对端确认（${ACK_TIMEOUT_MS / 1000}s 超时）")
            sendReq(id, mac, name)
            setTimeout(ACK_TIMEOUT_MS) {
                if (flowId == id && phase == Phase.WAIT_ACK) {
                    log("🎧 对端 ${ACK_TIMEOUT_MS / 1000}s 内未确认，流转取消（未断开本机耳机）")
                    clearFlow()
                    setStatus("对端未在 ${ACK_TIMEOUT_MS / 1000} 秒内确认，已取消（本机耳机未动）", error = true)
                }
            }
        }
    }

    /** 发起前校验；返回 null 表示可发起，否则返回给用户看的原因。 */
    private fun checkStart(app: Context, address: String): String? {
        if (flowId != null) return "已有流转在进行中，请等待完成"
        if (!AudioModule.canHandover(app)) return "请先启用「蓝牙耳机流转」模块并打开「允许耳机流转」开关"
        val h = host() ?: return "宿主未就绪，稍后再试"
        if (!h.isConnected) return "需要先连接对端，才能把耳机切过去"
        if (!hasBtPermissions(app)) return "缺少附近的设备权限（BLUETOOTH_CONNECT）"
        if (!AudioBridge.bluetoothOn(app)) return "本机蓝牙未开启"
        if (!AudioHandoverCodec.isValidMac(address)) return "耳机地址无效"
        if (!AudioBridge.isBondedAudio(app, address)) return "该耳机未与本机系统蓝牙配对"
        if (!AudioBridge.proxiesReady()) {
            AudioBridge.connectProxies(app)
            return "蓝牙服务尚未就绪，请稍后重试（${AudioBridge.proxyStatus()}）"
        }
        val st = AudioBridge.a2dpState(app, address)
        if (st != BluetoothProfile.STATE_CONNECTED) {
            return "耳机当前未连接本机（A2DP=${stateText(st)}），无法从本机切到对端；若耳机在对端，请点「把「耳机名」拉到本机」"
        }
        return null
    }

    /**
     * 发起「把对端连着的 [address] 耳机拉到本机」（2026-12-27 追加）。
     * 与 [startHandover] 方向相反：本机是接入方，对端（持有方）确认后断开耳机并通知本机连接。
     */
    fun startPull(ctx: Context, address: String) {
        val app = ctx.applicationContext
        main.post {
            val err = checkPullStart(app, address)
            if (err != null) {
                log("🎧 无法拉取对端耳机：$err")
                setStatus(err, error = true)
                return@post
            }
            val name = AudioBridge.localDeviceName(app, address) ?: "蓝牙耳机"
            val id = UUID.randomUUID().toString()
            flowId = id
            role = Role.TARGET
            phase = Phase.WAIT_PULL_ACK
            mac = AudioHandoverCodec.normalizeMac(address)
            deviceName = name
            startedAt = System.currentTimeMillis()
            released = false
            guardAttempts = 0
            lastInterceptAt = 0L
            registerWatch()
            setStatus("已请求把对端耳机「$name」拉到本机，等待对端确认…")
            log("🎧 → 请求把对端耳机「$name」（${masked(mac)}）拉到本机，等待对端确认（${ACK_TIMEOUT_MS / 1000}s 超时）")
            sendPull(id, mac, name)
            setTimeout(ACK_TIMEOUT_MS) {
                if (flowId == id && phase == Phase.WAIT_PULL_ACK) {
                    log("🎧 对端 ${ACK_TIMEOUT_MS / 1000}s 内未确认拉取请求，已取消")
                    clearFlow()
                    setStatus("对端未在 ${ACK_TIMEOUT_MS / 1000} 秒内确认，已取消", error = true)
                }
            }
        }
    }

    /** 拉取前校验；返回 null 表示可发起，否则返回给用户看的原因。 */
    private fun checkPullStart(app: Context, address: String): String? {
        if (flowId != null) return "已有流转在进行中，请等待完成"
        if (!AudioModule.canHandover(app)) return "请先启用「蓝牙耳机流转」模块并打开「允许耳机流转」开关"
        val h = host() ?: return "宿主未就绪，稍后再试"
        if (!h.isConnected) return "需要先连接对端，才能把对端耳机拉过来"
        if (!hasBtPermissions(app)) return "缺少附近的设备权限（BLUETOOTH_CONNECT）"
        if (!AudioBridge.bluetoothOn(app)) return "本机蓝牙未开启"
        if (!AudioHandoverCodec.isValidMac(address)) return "耳机地址无效"
        if (!AudioBridge.isBondedAudio(app, address)) return "该耳机未与本机系统蓝牙配对"
        if (!AudioBridge.proxiesReady()) {
            AudioBridge.connectProxies(app)
            return "蓝牙服务尚未就绪，请稍后重试（${AudioBridge.proxyStatus()}）"
        }
        if (AudioBridge.a2dpState(app, address) == BluetoothProfile.STATE_CONNECTED) {
            return "耳机当前已连接本机，无需拉取"
        }
        return null
    }

    /** 帧路由回调：对端请求接管（D 侧）。 */
    fun onReq(body: String) {
        val req = AudioHandoverCodec.parseReq(body)
        main.post {
            if (req == null) {
                log("🎧 收到畸形的耳机流转请求，已丢弃")
                return@post
            }
            val app = ctx() ?: return@post
            // 展示名优先用本机配对记录，不轻信对端传来的文本
            val name = AudioBridge.localDeviceName(app, req.mac)
                ?: req.name.ifEmpty { "蓝牙耳机" }
            if (!AudioModule.canHandover(app)) {
                log("🎧 收到耳机流转请求（${masked(req.mac)}），但本机未开启耳机流转，已拒绝")
                sendAck(req.id, false, AudioReason.PEER_DISABLED)
                return@post
            }
            if (flowId != null || _incoming.value != null) {
                log("🎧 本机正忙，拒绝耳机流转请求（${masked(req.mac)}）")
                sendAck(req.id, false, AudioReason.BUSY)
                return@post
            }
            if (!hasBtPermissions(app)) {
                sendAck(req.id, false, AudioReason.NO_PERMISSION)
                return@post
            }
            if (!AudioBridge.bluetoothOn(app)) {
                sendAck(req.id, false, AudioReason.NO_BT)
                return@post
            }
            if (!AudioBridge.isBondedAudio(app, req.mac)) {
                log("🎧 对端请求的耳机未与本机配对（${masked(req.mac)}），已拒绝")
                sendAck(req.id, false, AudioReason.NOT_PAIRED)
                return@post
            }
            if (!AudioBridge.a2dpProxyReady()) {
                // 正常链路建立时已预热代理；这里兜底补申请一次，仍不就绪则明确拒绝让对端重试
                AudioBridge.connectProxies(app)
                log("🎧 蓝牙代理尚未就绪，暂拒一次耳机流转请求（请稍后重试）")
                sendAck(req.id, false, AudioReason.NO_BT)
                return@post
            }
            presentIncoming(app, req.id, req.mac, name)
        }
    }

    /**
     * 帧路由回调：对端请求把本机连着的耳机拉到它那边（2026-12-27 追加，pull 方向）。
     * 本机是「持有方」：校验耳机当前确实连在本机 → 本机用户确认（或默认允许）→ 本机断开并交给对端。
     */
    fun onPull(body: String) {
        val req = AudioHandoverCodec.parseReq(body)
        main.post {
            if (req == null) {
                log("🎧 收到畸形的耳机拉取请求，已丢弃")
                return@post
            }
            val app = ctx() ?: return@post
            val name = AudioBridge.localDeviceName(app, req.mac) ?: req.name.ifEmpty { "蓝牙耳机" }
            if (!AudioModule.canHandover(app)) {
                log("🎧 收到拉取耳机请求（${masked(req.mac)}），但本机未开启耳机流转，已拒绝")
                sendAck(req.id, false, AudioReason.PEER_DISABLED)
                return@post
            }
            if (flowId != null || _incoming.value != null) {
                log("🎧 本机正忙，拒绝耳机拉取请求（${masked(req.mac)}）")
                sendAck(req.id, false, AudioReason.BUSY)
                return@post
            }
            if (!hasBtPermissions(app)) {
                sendAck(req.id, false, AudioReason.NO_PERMISSION)
                return@post
            }
            if (!AudioBridge.bluetoothOn(app)) {
                sendAck(req.id, false, AudioReason.NO_BT)
                return@post
            }
            if (!AudioBridge.isBondedAudio(app, req.mac)) {
                log("🎧 对端请求拉取的耳机未与本机配对（${masked(req.mac)}），已拒绝")
                sendAck(req.id, false, AudioReason.NOT_PAIRED)
                return@post
            }
            if (!AudioBridge.a2dpProxyReady()) {
                AudioBridge.connectProxies(app)
                log("🎧 蓝牙代理尚未就绪，暂拒一次耳机拉取请求（请稍后重试）")
                sendAck(req.id, false, AudioReason.NO_BT)
                return@post
            }
            if (AudioBridge.a2dpState(app, req.mac) != BluetoothProfile.STATE_CONNECTED) {
                log("🎧 对端请求拉取的耳机当前未连在本机（${masked(req.mac)}），已拒绝")
                sendAck(req.id, false, AudioReason.NOT_CONNECTED)
                return@post
            }
            presentPullIncoming(app, req.id, req.mac, name)
        }
    }

    /** 持有方收到拉取请求：本机确认（或默认允许）→ 回 ack(true) → 本机断开并交给对端。 */
    private fun presentPullIncoming(app: Context, id: String, reqMac: String, name: String) {
        flowId = id
        role = Role.SOURCE
        phase = Phase.WAIT_CONFIRM
        mac = AudioHandoverCodec.normalizeMac(reqMac)
        deviceName = name
        startedAt = System.currentTimeMillis()
        released = false
        guardAttempts = 0
        registerWatch()
        if (AudioModule.autoAcceptEnabled(app)) {
            log("🎧 ← 对端请求把本机耳机「$name」（${masked(mac)}）拉到对端；已开启「默认允许流转」，自动允许（不弹确认）")
            confirmPull(app, id, auto = true)
            return
        }
        _incoming.value = Incoming(id, name, masked(mac), pull = true)
        setStatus("对端请求把本机耳机「$name」拉到对端，等待你确认…")
        log("🎧 ← 对端请求把本机耳机「$name」（${masked(mac)}）拉到对端，等待本机用户允许 / 拒绝（${CONFIRM_TIMEOUT_MS / 1000}s 超时）")
        postIncomingNotification(app, id, name, pull = true)
        setTimeout(CONFIRM_TIMEOUT_MS) {
            if (flowId == id && phase == Phase.WAIT_CONFIRM) {
                log("🎧 本机 ${CONFIRM_TIMEOUT_MS / 1000}s 未确认，自动拒绝对端拉取请求")
                respondInternal(app, id, allow = false, reason = AudioReason.CONFIRM_TIMEOUT)
            }
        }
    }

    /** D 侧：校验通过后弹确认（应用内弹窗 + 高优先级通知），等用户允许 / 拒绝。 */
    private fun presentIncoming(app: Context, id: String, reqMac: String, name: String) {
        flowId = id
        role = Role.TARGET
        phase = Phase.WAIT_CONFIRM
        mac = AudioHandoverCodec.normalizeMac(reqMac)
        deviceName = name
        startedAt = System.currentTimeMillis()
        released = false
        guardAttempts = 0
        registerWatch()
        // 「默认允许流转」（2026-12-27）：本机信任对端时跳过确认，直接回 ack 允许。
        // onReq 已完成模块启用 / 总开关 / 配对 / 权限 / 蓝牙 / 代理 / 正忙 等校验，这里只省掉「点允许」。
        if (AudioModule.autoAcceptEnabled(app)) {
            log("🎧 ← 对端请求把耳机「$name」（${masked(mac)}）切到本机；已开启「默认允许流转」，自动允许（不弹确认）")
            approveIncoming(app, id, auto = true)
            return
        }
        _incoming.value = Incoming(id, name, masked(mac))
        setStatus("对端请求把耳机「$name」切到本机，等待你确认…")
        log("🎧 ← 对端请求把耳机「$name」（${masked(mac)}）切到本机，等待本机用户允许 / 拒绝（${CONFIRM_TIMEOUT_MS / 1000}s 超时）")
        postIncomingNotification(app, id, name, pull = false)
        setTimeout(CONFIRM_TIMEOUT_MS) {
            if (flowId == id && phase == Phase.WAIT_CONFIRM) {
                log("🎧 本机 ${CONFIRM_TIMEOUT_MS / 1000}s 未确认，自动拒绝对端的耳机流转请求")
                respondInternal(app, id, allow = false, reason = AudioReason.CONFIRM_TIMEOUT)
            }
        }
    }

    /** 帧路由回调：对端同步「它当前 A2DP 已连接的耳机」列表（`/audio/state`）。 */
    fun onState(body: String) {
        val state = AudioHandoverCodec.parseState(body)
        main.post {
            if (state == null) {
                log("🎧 收到畸形的耳机状态同步，已丢弃")
                return@post
            }
            val app = ctx()
            if (app == null || !AudioModule.canHandover(app)) {
                _peerEarphones.value = emptyList()
                return@post
            }
            val list = state.items.map { PeerEarphone(it.first, it.second) }
            if (list != _peerEarphones.value) {
                _peerEarphones.value = list
                log(
                    "🎧 ← 对端已连耳机：" +
                        if (list.isEmpty()) "（无）"
                        else list.joinToString("、") { "${it.name}（${masked(it.address)}）" }
                )
            }
            // 收到对方主动同步 → 回一份本机状态（标记 reply，对方收到 reply 不再回，避免两端来回互发）
            if (!state.reply) {
                if (AudioBridge.proxiesReady()) {
                    lastLocalStateSig = "\u0000"
                    pushLocalAudioState(app, force = false, reply = true)
                } else {
                    AudioBridge.connectProxies(app)
                    scheduleStatePush()
                }
            }
        }
    }

    /** 用户点了允许 / 拒绝（应用内弹窗或通知按钮）。 */
    fun respond(ctx: Context, id: String, allow: Boolean) {
        val app = ctx.applicationContext
        main.post { respondInternal(app, id, allow, null) }
    }

    private fun respondInternal(app: Context, id: String, allow: Boolean, reason: String?) {
        val inc = _incoming.value
        if (flowId != id || phase != Phase.WAIT_CONFIRM || inc == null || inc.id != id) {
            return
        }
        cancelTimeout()
        _incoming.value = null
        cancelNotification(app)
        if (!allow) {
            val why = reason ?: AudioReason.DENIED
            sendAck(id, false, why)
            // SOURCE（pull 请求待确认）→ 本机是持有方；TARGET（普通接管请求待确认）→ 本机是接入方
            val what = if (role == Role.SOURCE) "拉取耳机请求" else "耳机流转请求"
            log("🎧 已拒绝对端${what}「$deviceName」：${AudioReason.text(why)}")
            clearFlow()
            setStatus(
                if (why == AudioReason.CONFIRM_TIMEOUT) "超时未确认，已自动拒绝对端${what}"
                else "已拒绝对端${what}",
                error = true,
            )
            return
        }
        if (role == Role.SOURCE) confirmPull(app, id, auto = false)
        else approveIncoming(app, id, auto = false)
    }

    /**
     * 持有方（本机）已决定允许对端拉取：回 ack(true) 后立刻开始断开本机耳机。
     * 之后的释放 → GO → 等 result 与「切到对端」完全同一套（角色同为 SOURCE，均由本机释放耳机）。
     */
    private fun confirmPull(app: Context, id: String, auto: Boolean) {
        if (!AudioModule.canHandover(app)) {
            sendAck(id, false, AudioReason.PEER_DISABLED)
            log("🎧 已允许但本机「耳机流转」已关闭，改为拒绝拉取")
            clearFlow()
            setStatus("耳机流转已关闭，已拒绝对端拉取请求", error = true)
            return
        }
        sendAck(id, true, AudioReason.OK)
        log(
            (if (auto) "🎧 已自动允许对端拉取耳机「$deviceName」（默认允许流转已开启）" else "🎧 已允许对端拉取耳机「$deviceName」") +
                "，开始断开本机耳机（A2DP → HFP）"
        )
        setStatus(if (auto) "已自动允许拉取，正在断开本机耳机…" else "已允许拉取，正在断开本机耳机…")
        beginRelease(app, id)
    }

    /** 持有方从这一刻开始断开本机耳机（A2DP → HFP）；失败 / 断链 / 策略关闭走回滚重连。 */
    private fun beginRelease(app: Context, id: String) {
        phase = Phase.RELEASING_A2DP
        // 从这一刻起耳机可能离机：失败 / 链路断开 / 策略关闭都要走回滚重连
        released = true
        goSentAt = 0L
        val ok = AudioBridge.disconnectA2dp(app, mac)
        if (!ok) log("🎧 A2DP.disconnect 未受理（返回 false），仍等待广播 / 回读判状态")
        setTimeout(RELEASE_STEP_TIMEOUT_MS) { onReleaseStepTimeout(id, Phase.RELEASING_A2DP) }
    }

    /**
     * D 侧已决定允许（用户点允许，或「默认允许流转」自动放行）：
     * 再校验一次策略 → 回 ack(true) → 进入等待对端释放耳机（GO）。
     */
    private fun approveIncoming(app: Context, id: String, auto: Boolean) {
        // 等待确认 / 自动允许期间策略可能被关掉，允许前再校验一次
        if (!AudioModule.canHandover(app)) {
            sendAck(id, false, AudioReason.PEER_DISABLED)
            log("🎧 已允许但本机「耳机流转」已关闭，改为拒绝")
            clearFlow()
            setStatus("耳机流转已关闭，已拒绝对端请求", error = true)
            return
        }
        sendAck(id, true, AudioReason.OK)
        phase = Phase.WAIT_GO
        setStatus(if (auto) "已自动允许，等待对端断开耳机…" else "已允许，等待对端断开耳机…")
        log(
            (if (auto) "🎧 已自动允许对端接管请求（默认允许流转已开启）" else "🎧 已允许对端接管请求") +
                "，等待对端释放耳机（${GO_TIMEOUT_MS / 1000}s 内未收到释放通知则取消）"
        )
        setTimeout(GO_TIMEOUT_MS) {
            if (flowId == id && phase == Phase.WAIT_GO) {
                log("🎧 对端 ${GO_TIMEOUT_MS / 1000}s 内未释放耳机（未收到 GO），流转取消")
                sendResult(id, false, AudioReason.RELEASE_FAILED)
                clearFlow()
                setStatus("对端未在 ${GO_TIMEOUT_MS / 1000} 秒内释放耳机，流转已取消", error = true)
            }
        }
    }

    /** 帧路由回调：对端确认（「切到对端」时本机是释放方；「拉到本机」时本机是拉取方）。 */
    fun onAck(body: String) {
        val ack = AudioHandoverCodec.parseAck(body)
        main.post {
            if (ack == null) {
                log("🎧 收到畸形的流转确认，已忽略")
                return@post
            }
            val id = flowId
            if (id == null || ack.id != id) {
                log("🎧 收到过期或未知的流转确认，已忽略")
                return@post
            }
            when {
                role == Role.SOURCE && phase == Phase.WAIT_ACK -> onAckAsReleaser(id, ack)
                role == Role.TARGET && phase == Phase.WAIT_PULL_ACK -> onAckAsPuller(id, ack)
                else -> log("🎧 收到与当前阶段不匹配的流转确认，已忽略")
            }
        }
    }

    /** 本机是持有方：请求对端接管（「切到对端」）后收到对端允许 / 拒绝。 */
    private fun onAckAsReleaser(id: String, ack: AudioHandoverCodec.Ack) {
        cancelTimeout()
        if (!ack.accept) {
            val why = AudioReason.text(ack.reason.ifEmpty { AudioReason.DENIED })
            log("🎧 对端未允许接管「$deviceName」：$why")
            finishSource("对端未允许：$why", rollback = false)
            return
        }
        val app = ctx()
        if (app == null) {
            finishSource("宿主上下文丢失，已取消", rollback = false)
            return
        }
        log("🎧 对端已允许接管「$deviceName」，开始断开本机耳机（A2DP → HFP）")
        setStatus("对端已允许，正在断开本机耳机…")
        beginRelease(app, id)
    }

    /** 本机是拉取发起方（「拉到本机」）后收到对端（持有方）允许 / 拒绝。 */
    private fun onAckAsPuller(id: String, ack: AudioHandoverCodec.Ack) {
        cancelTimeout()
        if (!ack.accept) {
            val why = AudioReason.text(ack.reason.ifEmpty { AudioReason.DENIED })
            log("🎧 对端未允许把「$deviceName」拉到本机：$why")
            clearFlow()
            setStatus("对端未允许：$why", error = true)
            return
        }
        phase = Phase.WAIT_GO
        setStatus("对端已允许，等待对端断开耳机…")
        log("🎧 对端已允许把「$deviceName」拉到本机，等待对端释放耳机（${GO_TIMEOUT_MS / 1000}s 内未收到释放通知则取消）")
        setTimeout(GO_TIMEOUT_MS) {
            if (flowId == id && phase == Phase.WAIT_GO) {
                log("🎧 对端 ${GO_TIMEOUT_MS / 1000}s 内未释放耳机（未收到 GO），拉取取消")
                clearFlow()
                setStatus("对端未在 ${GO_TIMEOUT_MS / 1000} 秒内释放耳机，流转已取消", error = true)
            }
        }
    }

    /** 帧路由回调：对端已释放耳机，开始连接（D 侧）。 */
    fun onGo(body: String) {
        val go = AudioHandoverCodec.parseGo(body)
        main.post {
            val id = flowId
            if (go == null) {
                log("🎧 收到畸形的 GO 帧，已忽略")
                return@post
            }
            if (id == null || go.id != id || role != Role.TARGET || phase != Phase.WAIT_GO) {
                log("🎧 收到过期或未知的 GO，已忽略")
                return@post
            }
            cancelTimeout()
            val app = ctx()
            if (app == null) {
                sendResult(id, false, AudioReason.ABORTED)
                clearFlow()
                setStatus("宿主上下文丢失，流转失败", error = true)
                return@post
            }
            phase = Phase.CONNECTING
            connectStartedAt = System.currentTimeMillis()
            setStatus("对端已断开耳机，正在连接…")
            val already = AudioBridge.a2dpState(app, mac) == BluetoothProfile.STATE_CONNECTED
            val ok = if (already) true else AudioBridge.connectA2dp(app, mac)
            if (already) {
                targetConnected(id)
                return@post
            }
            if (!ok) {
                log("🎧 A2DP.connect 返回 false，接管失败")
                sendResult(id, false, AudioReason.CONNECT_FAILED)
                clearFlow()
                setStatus("接管失败：蓝牙栈拒绝连接（A2DP.connect 返回 false）", error = true)
                return@post
            }
            setTimeout(CONNECT_TIMEOUT_MS) {
                if (flowId == id && phase == Phase.CONNECTING) {
                    log("🎧 等待 A2DP 已连接广播超时（${CONNECT_TIMEOUT_MS / 1000}s），接管失败")
                    sendResult(id, false, AudioReason.CONNECT_TIMEOUT)
                    clearFlow()
                    setStatus("接管失败：${CONNECT_TIMEOUT_MS / 1000} 秒内耳机未连上", error = true)
                }
            }
        }
    }

    /** 帧路由回调：对端接管结果（S 侧）。 */
    fun onResult(body: String) {
        val res = AudioHandoverCodec.parseResult(body)
        main.post {
            val id = flowId
            if (res == null) {
                log("🎧 收到畸形的流转结果，已忽略")
                return@post
            }
            if (id == null || res.id != id || role != Role.SOURCE ||
                (phase != Phase.GUARD && phase != Phase.RELEASING_A2DP && phase != Phase.RELEASING_HFP)
            ) {
                log("🎧 收到过期或未知的流转结果，已忽略")
                return@post
            }
            cancelTimeout()
            if (res.ok) {
                val cost = System.currentTimeMillis() - startedAt
                val name = deviceName
                val readMac = mac
                log("🎧 对端接管成功「$name」（流转用时 ${"%.1f".format(cost / 1000.0)}s），完成")
                clearFlow()
                setStatus("已完成：耳机「$name」已切到对端（用时 ${"%.1f".format(cost / 1000.0)} 秒）")
                main.postDelayed({
                    if (flowId != null) return@postDelayed
                    val app = ctx() ?: return@postDelayed
                    log(
                        "🎧 发起端回读：A2DP=${stateText(AudioBridge.a2dpState(app, readMac))}" +
                            "｜HFP=${stateText(AudioBridge.hfpState(app, readMac))}"
                    )
                }, READBACK_MS)
            } else {
                val why = AudioReason.text(res.reason.ifEmpty { AudioReason.CONNECT_FAILED })
                log("🎧 对端接管失败：$why")
                finishSource("对端接管失败：$why", rollback = released)
            }
        }
    }

    /** 链路断开（由 LinkHub.setState 调用）。 */
    fun onLinkStateChanged(connected: Boolean) {
        if (connected) {
            main.post { onLinkUp() }
            return
        }
        main.post {
            // 先收拾「已连耳机状态同步」：断链后对端状态作废、本机监听也撤掉
            unregisterStateWatch()
            _peerEarphones.value = emptyList()
            lastLocalStateSig = "\u0000"
            val id = flowId ?: return@post
            val r = role ?: return@post
            val p = phase
            log("🎧 链路已断开，耳机流转中止（${roleLabel(r)}，阶段=${p.name}）")
            cancelTimeout()
            when {
                r == Role.SOURCE && released ->
                    finishSource("链路已断开，流转中止", rollback = true)
                r == Role.TARGET && _incoming.value != null -> {
                    // 还没回 ack 就断链：本机直接清掉确认请求，对端等 ack 超时会自行结束
                    _incoming.value = null
                    clearFlow()
                    setStatus("链路已断开，流转中止", error = true)
                }
                else -> {
                    clearFlow()
                    setStatus("链路已断开，流转中止", error = true)
                }
            }
        }
    }

    /** 模块停用 / 开关变更时调用（由 [AudioModule] 转发）。 */
    fun onPolicyChanged(ctx: Context) {
        val app = ctx.applicationContext
        main.post {
            // 开关打开 / 模块启用：注册已连耳机监听并同步一次；关闭：撤回监听、清对端状态并告知对端清空
            if (AudioModule.canHandover(app)) {
                registerStateWatch()
                if (host()?.isConnected == true) scheduleStatePush()
            } else {
                unregisterStateWatch()
                _peerEarphones.value = emptyList()
                val hadSig = lastLocalStateSig
                lastLocalStateSig = ""
                if (host()?.isConnected == true && hadSig.isNotEmpty()) {
                    send(Paths.AUDIO_STATE, AudioHandoverCodec.encodeState(emptyList()))
                }
            }
            if (flowId == null) return@post
            if (AudioModule.canHandover(app)) return@post
            val id = flowId ?: return@post
            val r = role
            val p = phase
            log("🎧 耳机流转已关闭，进行中的流转中止（阶段=${p.name}）")
            when {
                r == Role.TARGET && p == Phase.WAIT_CONFIRM ->
                    respondInternal(app, id, allow = false, reason = AudioReason.PEER_DISABLED)
                r == Role.SOURCE && p == Phase.WAIT_CONFIRM ->
                    // pull 请求待本机确认时策略被关：回 ack(false) 让对端别干等
                    respondInternal(app, id, allow = false, reason = AudioReason.ABORTED)
                r == Role.TARGET -> {
                    sendResult(id, false, AudioReason.ABORTED)
                    clearFlow()
                    setStatus("耳机流转已关闭，已取消本次流转", error = true)
                }
                r == Role.SOURCE && p != Phase.WAIT_ACK ->
                    finishSource("耳机流转已关闭，流转中止", rollback = released)
                else -> {
                    clearFlow()
                    setStatus("耳机流转已关闭，已取消本次请求", error = true)
                }
            }
        }
    }

    // ---------------------------------------------------------------- 发起端：释放与守护

    private fun onReleaseStepTimeout(id: String, forPhase: Phase) {
        if (flowId != id || phase != forPhase) return
        val app = ctx()
        if (app == null) {
            finishSource("宿主上下文丢失，流转失败", rollback = released)
            return
        }
        when (forPhase) {
            Phase.RELEASING_A2DP -> {
                val st = AudioBridge.a2dpState(app, mac)
                if (st == BluetoothProfile.STATE_DISCONNECTED ||
                    st == BluetoothProfile.STATE_DISCONNECTING ||
                    st == AudioBridge.STATE_UNAVAILABLE
                ) {
                    log("🎧 A2DP 未收到断开广播但回读为「${stateText(st)}」，继续断 HFP")
                    beginReleaseHfp(id)
                } else {
                    log("🎧 断开 A2DP 超时（当前「${stateText(st)}」），流转失败")
                    finishSource("本机断开耳机失败：A2DP 仍连接", rollback = false)
                }
            }
            Phase.RELEASING_HFP -> {
                val st = AudioBridge.hfpState(app, mac)
                if (st == BluetoothProfile.STATE_DISCONNECTED ||
                    st == BluetoothProfile.STATE_DISCONNECTING ||
                    st == AudioBridge.STATE_UNAVAILABLE
                ) {
                    log("🎧 HFP 未收到断开广播但回读为「${stateText(st)}」，继续通知对端连接")
                    finishReleaseAndGo(id)
                } else {
                    log("🎧 断开 HFP 超时（当前「${stateText(st)}」），流转失败")
                    finishSource("本机断开耳机失败：HFP 仍连接", rollback = true)
                }
            }
            else -> Unit
        }
    }

    /** A2DP 已断开（广播或回读确认）→ 断开 HFP；HFP 本就不在连接态则直接进入 GO。 */
    private fun beginReleaseHfp(id: String) {
        if (flowId != id || phase != Phase.RELEASING_A2DP) return
        val app = ctx() ?: run {
            finishSource("宿主上下文丢失，流转失败", rollback = true)
            return
        }
        cancelTimeout()
        phase = Phase.RELEASING_HFP
        val st = AudioBridge.hfpState(app, mac)
        if (st != BluetoothProfile.STATE_CONNECTED && st != BluetoothProfile.STATE_CONNECTING) {
            log("🎧 HFP 当前不在连接态（${stateText(st)}），跳过 HFP 断开，直接通知对端")
            finishReleaseAndGo(id)
            return
        }
        val ok = AudioBridge.disconnectHeadset(app, mac)
        if (!ok) log("🎧 HFP.disconnect 未受理（返回 false），仍等待广播 / 回读判状态")
        setTimeout(RELEASE_STEP_TIMEOUT_MS) { onReleaseStepTimeout(id, Phase.RELEASING_HFP) }
    }

    /** 耳机已从本机释放：进入守护阶段，稍等 ACL 释放后发 GO 并开结果超时。 */
    private fun finishReleaseAndGo(id: String) {
        if (flowId != id) return
        // phase 已在 GUARD / IDLE 说明本次释放已处理过（广播与定时器可能先后到），幂等返回
        if (phase != Phase.RELEASING_HFP && phase != Phase.RELEASING_A2DP) return
        cancelTimeout()
        phase = Phase.GUARD
        guardAttempts = 0
        lastInterceptAt = 0L
        setStatus("本机已断开耳机，等待对端连接…")
        log("🎧 本机耳机已释放（A2DP+HFP 断开），${RELEASE_SETTLE_MS}ms 后通知对端连接")
        main.postDelayed({
            if (flowId != id || phase != Phase.GUARD) return@postDelayed
            goSentAt = System.currentTimeMillis()
            sendGo(id)
            log("🎧 → 已通知对端开始连接，进入回连守护（窗口 ${AudioGuardPolicy.WINDOW_MS / 1000}s，最多顶回 ${AudioGuardPolicy.MAX_ATTEMPTS} 次）")
            setTimeout(RESULT_TIMEOUT_MS) {
                if (flowId == id && phase == Phase.GUARD) {
                    log("🎧 对端 ${RESULT_TIMEOUT_MS / 1000}s 内未回执接管结果，判定失败")
                    finishSource("对端连接超时（${RESULT_TIMEOUT_MS / 1000} 秒未回执）", rollback = true)
                }
            }
        }, RELEASE_SETTLE_MS)
    }

    private fun onA2dpChanged(id: String, r: Role, prev: Int, st: Int) {
        log("🎧 ${roleLabel(r)}：A2DP ${stateText(prev)} → ${stateText(st)}")
        when (r) {
            Role.SOURCE -> when (phase) {
                Phase.RELEASING_A2DP -> if (st == BluetoothProfile.STATE_DISCONNECTED) beginReleaseHfp(id)
                Phase.GUARD -> if (st == BluetoothProfile.STATE_CONNECTING || st == BluetoothProfile.STATE_CONNECTED) {
                    maybeIntercept(id)
                }
                else -> Unit
            }
            Role.TARGET -> if (phase == Phase.CONNECTING && st == BluetoothProfile.STATE_CONNECTED) {
                targetConnected(id)
            }
        }
    }

    private fun onHfpChanged(id: String, r: Role, prev: Int, st: Int) {
        log("🎧 ${roleLabel(r)}：HFP ${stateText(prev)} → ${stateText(st)}")
        if (r != Role.SOURCE) return
        when (phase) {
            Phase.RELEASING_HFP -> if (st == BluetoothProfile.STATE_DISCONNECTED) finishReleaseAndGo(id)
            Phase.GUARD -> if (st == BluetoothProfile.STATE_CONNECTING || st == BluetoothProfile.STATE_CONNECTED) {
                maybeIntercept(id)
            }
            else -> Unit
        }
    }

    /** 守护阶段：耳机回连本机 → 立刻再次断开顶回；有窗口与次数上限。 */
    private fun maybeIntercept(id: String) {
        if (flowId != id || role != Role.SOURCE || phase != Phase.GUARD) return
        val app = ctx() ?: return
        val now = System.currentTimeMillis()
        val elapsed = now - goSentAt
        val a2 = AudioBridge.a2dpState(app, mac)
        val hf = AudioBridge.hfpState(app, mac)
        if (!AudioGuardPolicy.shouldIntercept(a2, hf, guardAttempts, elapsed)) return
        if (now - lastInterceptAt < AudioGuardPolicy.MIN_INTERVAL_MS) return
        lastInterceptAt = now
        guardAttempts++
        log("🎧 耳机回连本机（第 $guardAttempts 次），再次断开顶回")
        setStatus("耳机回连本机，正在再次断开（第 $guardAttempts 次）…")
        AudioBridge.disconnectA2dp(app, mac)
        AudioBridge.disconnectHeadset(app, mac)
    }

    /** 接管端：A2DP 已连接广播到达 → 成功，回执并发状态。 */
    private fun targetConnected(id: String) {
        if (flowId != id || role != Role.TARGET || phase != Phase.CONNECTING) return
        cancelTimeout()
        val cost = System.currentTimeMillis() - connectStartedAt
        val name = deviceName
        val readMac = mac
        log("🎧 耳机已连上本机（connect 后 ${cost}ms 收到已连接），接管成功")
        sendResult(id, true, AudioReason.OK)
        clearFlow()
        setStatus("已完成：耳机「$name」已切到本机（${"%.1f".format(cost / 1000.0)} 秒）")
        // 延迟回读：HFP 通常随后由耳机自己连上，记一句方便排查
        main.postDelayed({
            if (flowId != null) return@postDelayed
            val app = ctx() ?: return@postDelayed
            log(
                "🎧 接管端回读：A2DP=${stateText(AudioBridge.a2dpState(app, readMac))}" +
                    "｜HFP=${stateText(AudioBridge.hfpState(app, readMac))}"
            )
        }, READBACK_MS)
    }

    // ---------------------------------------------------------------- 结束与回滚

    /**
     * 发起端收尾：清除流程状态；[rollback] 为 true 时尝试重新连接本机耳机。
     * 失败时给出明确结论（含回读确认），不留「怎么没声音了」的黑盒。
     */
    private fun finishSource(text: String, rollback: Boolean) {
        val app = ctx()
        val needRollback = rollback && released && app != null && AudioHandoverCodec.isValidMac(mac)
        val rollbackMac = mac
        val rollbackName = deviceName
        cancelTimeout()
        clearFlow()
        if (!needRollback) {
            setStatus(text, error = true)
            return
        }
        // needRollback 为 true 已保证 app 非空
        val a = app!!
        val st = AudioBridge.a2dpState(a, rollbackMac)
        if (st == BluetoothProfile.STATE_CONNECTED) {
            setStatus("$text；本机耳机仍保持连接", error = true)
            return
        }
        if (st == BluetoothProfile.STATE_CONNECTING) {
            setStatus("$text；本机耳机会自动连回", error = true)
            return
        }
        log("🎧 流转失败，回滚：尝试重新连接本机耳机「$rollbackName」（A2DP.connect）")
        val ok = AudioBridge.connectA2dp(a, rollbackMac)
        if (!ok) log("🎧 回滚 connect 返回 false，等待回读确认")
        setStatus("$text；已尝试回滚连回本机耳机…", error = true)
        main.postDelayed({
            if (flowId != null) return@postDelayed
            val after = AudioBridge.a2dpState(a, rollbackMac)
            log("🎧 回滚后回读：A2DP=${stateText(after)}")
            if (after == BluetoothProfile.STATE_CONNECTED) {
                setStatus("$text；已回滚，耳机重新连回本机", error = true)
            } else {
                setStatus("$text；回滚未连上，请在系统蓝牙里手动连接耳机", error = true)
            }
        }, READBACK_MS)
    }

    /** 清空所有流程状态（主线程调用）。注意：不改最终状态文案。 */
    private fun clearFlow() {
        cancelTimeout()
        unregisterWatch()
        val app = ctx()
        if (app != null) cancelNotification(app)
        flowId = null
        role = null
        phase = Phase.IDLE
        mac = ""
        deviceName = ""
        startedAt = 0L
        connectStartedAt = 0L
        released = false
        guardAttempts = 0
        lastInterceptAt = 0L
        goSentAt = 0L
        _incoming.value = null
    }

    // ---------------------------------------------------------------- 确认通知

    private fun canPost(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED

    private fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val ch = NotificationChannel(
            CHANNEL_ID,
            "耳机流转确认",
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "对端请求把蓝牙耳机切到本机时，在这里允许或拒绝"
            lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(ch)
    }

    private fun postIncomingNotification(ctx: Context, id: String, name: String, pull: Boolean) {
        if (!canPost(ctx)) {
            log("🎧 未授予通知权限，后台看不到耳机流转确认（请把应用切到前台确认）")
            return
        }
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        ensureChannel(ctx)
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val allowPi = PendingIntent.getBroadcast(
            ctx, NOTIF_ID,
            Intent(ctx, AudioHandoverReceiver::class.java)
                .setAction(ACTION_ALLOW).putExtra(EXTRA_REQUEST_ID, id),
            flags,
        )
        val denyPi = PendingIntent.getBroadcast(
            ctx, NOTIF_ID,
            Intent(ctx, AudioHandoverReceiver::class.java)
                .setAction(ACTION_DENY).putExtra(EXTRA_REQUEST_ID, id),
            flags,
        )
        val openPi = PendingIntent.getActivity(
            ctx, NOTIF_ID,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            flags,
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle(if (pull) "对端请求拉取蓝牙耳机" else "对端请求接管蓝牙耳机")
            .setContentText(
                if (pull) "对端请求把本机耳机「$name」拉到对端，是否允许？"
                else "对端请求把「$name」切到本机，是否允许？"
            )
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText(
                        if (pull) {
                            "对端请求把本机蓝牙耳机「$name」拉到对端，是否允许？\n" +
                                "允许后本机会断开该耳机、对端尝试连接；拒绝则本机耳机保持原样。"
                        } else {
                            "对端请求把蓝牙耳机「$name」切到本机，是否允许？\n" +
                                "允许后对端会断开该耳机、本机尝试连接；拒绝则对端保持原样。"
                        }
                    )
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
            .onFailure { Log.w(TAG, "post audio handover notification failed: ${it.message}") }
    }

    private fun cancelNotification(ctx: Context) {
        runCatching {
            ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_TAG, NOTIF_ID)
        }
    }
}

/**
 * 耳机流转确认通知里「允许 / 拒绝」按钮的落点。
 * exported=false + 显式 Intent（PendingIntent 送达），第三方无法伪造确认。
 */
class AudioHandoverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(AudioHandover.EXTRA_REQUEST_ID) ?: return
        when (intent.action) {
            AudioHandover.ACTION_ALLOW -> AudioHandover.respond(context, id, allow = true)
            AudioHandover.ACTION_DENY -> AudioHandover.respond(context, id, allow = false)
        }
    }
}
