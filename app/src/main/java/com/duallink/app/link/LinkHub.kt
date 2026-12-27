package com.duallink.app.link

import android.app.ActivityManager
import android.app.KeyguardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import android.util.Log
import com.duallink.app.audio.AudioHandover
import com.duallink.app.media.MediaBridge
import com.duallink.app.media.MediaMirror
import com.duallink.app.media.MediaWake
import com.duallink.app.media.WakeAlert
import com.duallink.app.model.MEDIA_LAUNCH_ID_MAX
import com.duallink.app.model.MEDIA_LAUNCH_REASON_MAX
import com.duallink.app.model.Role
import com.duallink.app.model.canControlPeerMedia
import com.duallink.app.model.isValidWakePkg
import com.duallink.app.model.mayControlPeer
import com.duallink.app.model.mediaSwitchesToPreset
import com.duallink.app.model.mediaWakeRejectReason
import com.duallink.app.model.peerMayControlMe
import com.duallink.app.model.sanitizeWakeApps
import com.duallink.app.model.shouldSendNotification
import com.duallink.app.model.switchesToPreset
import com.duallink.app.module.CapabilityGateway
import com.duallink.app.module.GuardConfirm
import com.duallink.app.module.ModuleHost
import com.duallink.app.module.ModuleRegistry
import com.duallink.app.notif.NotifListenerService
import com.duallink.app.notif.NotifRenderer
import com.duallink.app.prefs.Prefs
import com.duallink.app.prefs.Prefs.applyModuleDefaultsOnce
import com.duallink.app.prefs.Prefs.DIRECTION_SOURCE_LOCAL
import com.duallink.app.prefs.Prefs.DIRECTION_SOURCE_PEER
import com.duallink.app.prefs.Prefs.mediaDirectionSource
import com.duallink.app.prefs.Prefs.mediaEnabled
import com.duallink.app.prefs.Prefs.mediaPreset
import com.duallink.app.prefs.Prefs.mediaWakeApps
import com.duallink.app.prefs.Prefs.mirrorEnabled
import com.duallink.app.prefs.Prefs.notifWhitelist
import com.duallink.app.prefs.Prefs.notifWhitelistEnabled
import com.duallink.app.prefs.Prefs.mirrorPreset
import com.duallink.app.prefs.Prefs.directionSource
import com.duallink.app.prefs.Prefs.lastPeerId
import com.duallink.app.prefs.Prefs.trustedPeerIds
import com.duallink.app.prefs.Prefs.peerIdentityKeys
import com.duallink.app.prefs.Prefs.rememberPeerIdentityKey
import com.duallink.app.prefs.Prefs.rememberPeerName
import com.duallink.app.prefs.Prefs.resetPeerBinding
import com.duallink.app.prefs.Prefs.primaryControlsSecondary
import com.duallink.app.prefs.Prefs.primaryToSecondary
import com.duallink.app.prefs.Prefs.role
import com.duallink.app.prefs.Prefs.secondaryControlsPrimary
import com.duallink.app.prefs.Prefs.secondaryToPrimary
import com.duallink.app.rom.OverlayAccess
import com.duallink.app.security.IdentityKeyStore
import com.duallink.proto.Frame
import com.duallink.proto.HandshakeCrypto
import com.duallink.proto.IdentityKeys
import com.duallink.proto.JsonFlat
import com.duallink.proto.MediaAction
import com.duallink.proto.MediaCmd
import com.duallink.proto.MediaLaunchAck
import com.duallink.proto.MediaLaunchReq
import com.duallink.proto.MediaState
import com.duallink.proto.MediaWakeApp
import com.duallink.proto.MediaWakeList
import com.duallink.proto.NotifPayload
import com.duallink.proto.Paths
import com.duallink.proto.SessionNonce
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.zip.CRC32

/**
 * 进程内的链路中枢。
 *
 * 为什么需要它：NotificationListenerService 是系统托管的独立组件，
 * 生命周期和 Activity 无关 —— 通知来了必须能直接拿到链路，不能依赖 UI 活着。
 */
object LinkHub {

    private const val TAG = "DualLink-Hub"
    private const val LOG_MAX = 200
    private const val DEDUP_MAX = 500

    /** 白名单诊断日志里最多列出多少个包名，防止用户勾了几百个应用时把日志刷爆。 */
    private const val WL_LOG_MAX = 20

    /** 对账表上限：只留最近这么多条，超出的丢最旧（对账是「尽力补齐」，不是账本）。 */
    private const val SYNC_MAX = 200

    /** 唤醒回执超时（毫秒）：超时后提示对端未响应，不让「正在唤醒…」一直挂着。 */
    private const val WAKE_ACK_TIMEOUT_MS = 5000L

    @Volatile
    private var appCtx: Context? = null

    @Volatile
    var session: LinkSession? = null

    /**
     * 用户是否刚发起过「断开」命令（#20 防丢报警）。
     *
     * 链路层只认「连上 / 断开」这个结果，分不清是人自己掐的、还是手机被拿走走远了；
     * 而防丢报警恰恰只能对后者响。命令入口在用户点断开/连接时打标记，
     * [setState] 广播时带走、并在用掉后立刻清掉——它描述的只是「这一次断开」，
     * 残留下来就会把下一次真正的意外断线误判成人主动操作，让报警永远不响。
     */
    @Volatile
    private var userStopRequested: Boolean = false

    /** 用户点了「断开」：随后观察到的这次断开算预期内，不触发防丢报警。 */
    fun markUserStop() {
        userStopRequested = true
    }

    /** 用户点了「连接 / 监听」：撤掉上一次的主动断开标记。 */
    fun clearUserStop() {
        userStopRequested = false
    }

    @Volatile
    var state: LinkState = LinkState.IDLE
        private set

    /** UI 挂上来的日志回调；UI 不在时日志只进环形缓冲。 */
    @Volatile
    var uiLog: ((String) -> Unit)? = null

    // ---- 监听器健康（HyperOS 会「假在线」：授权位有、live 列表没有）----
    @Volatile
    var listenerConnected: Boolean = false
    @Volatile
    var lastNotifAt: Long = 0L

    // ---- 对端信息（/hello 得到）----
    @Volatile
    var peerDeviceId: String = ""
    @Volatile
    var peerRole: String = ""
    @Volatile
    var peerEnabled: Boolean = true
    @Volatile
    var peerP2s: Boolean = true
    @Volatile
    var peerS2p: Boolean = false

    @Volatile
    var lastRttMs: Long = -1

    // ---- 握手期暂存（hello v4：密钥确认通过前不落定对端信任与状态）----
    private class PendingPeer(val pid: String, val claims: HandshakeCrypto.HelloClaims)

    /** 本轮 attach 时 [buildHello] 生成的完整声明；establishCrypto 用它参与握手摘要。 */
    @Volatile
    private var localHelloClaims: HandshakeCrypto.HelloClaims? = null

    /** 已通过验签 / 准入预检、但尚未收到对端密钥确认的 hello。 */
    @Volatile
    private var pendingPeer: PendingPeer? = null

    // ---- 音乐播放控制（§5.8）----
    /** 对端推过来的播放状态（对端没在放歌时 hasSession=false）。 */
    @Volatile
    var peerMedia: MediaState = MediaState()

    /** 本机当前的播放状态（UI 上那行「本机：xxx」）。 */
    @Volatile
    var localMedia: MediaState = MediaState()

    @Volatile
    var peerMediaEnabled: Boolean = false
    @Volatile
    var peerMediaP2s: Boolean = false
    @Volatile
    var peerMediaS2p: Boolean = true

    private val mediaHandler = Handler(Looper.getMainLooper())

    // ---- 唤醒对端音乐软件（2026-12-27）----
    // 语义：每台手机**各自**在 Prefs 里设置「本机允许被对端唤醒的音乐软件」列表，
    // 只把列表经 /media/wake 单向同步给对端、画成对端卡片上的按钮；对端点按钮时
    // 发 /media/launch{pkg}，收到的一端再按**自己**的列表校验后才启动。
    // 这里放：对端同步来的列表（供主页画按钮）+ 本次唤醒请求的瞬时状态。

    /** 正在等待回执的唤醒请求 id；空串 = 没有在途请求。 */
    @Volatile
    var wakePendingId: String = ""
        private set

    /** 在途唤醒请求的目标展示名（回执 / 超时文案用）；无在途请求时为空串。 */
    @Volatile
    private var wakePendingLabel: String = ""

    /**
     * 对端经 `/media/wake` 同步来的「对端允许被唤醒的音乐软件」列表（已清洗）：
     * 本机音乐控制卡片据此给对端逐个画「唤醒对端「X」」按钮。
     * 仅内存态：断链即清空，重连后握手完成时对端会重发。
     */
    @Volatile
    var peerWakeApps: List<MediaWakeApp> = emptyList()
        private set

    /** 最近一次唤醒的结果文案（给主页音乐控制卡片显示）；空串 = 还没有发起过。 */
    @Volatile
    var wakeStatus: String = ""
        private set

    /** 最近一次唤醒结果的语气：0 = 进行中 / 中性，1 = 成功，-1 = 失败（UI 据此选颜色）。 */
    @Volatile
    var wakeStatusTone: Int = 0
        private set

    /** 本机稳定 ID（方案 §5.6.5：SHA-256(ANDROID_ID)[0..16]），用于传输角色协商。 */
    var deviceId: String = ""
        private set

    private val ring = ArrayDeque<String>()
    private val dedup = LinkedHashSet<String>()

    // ---- 对账补发状态（阶段三 #8 / L-02 / V-01）----
    // 两张表刻意都是进程内内存态：断链窗口远短于「App 被杀」，进程被杀属于冷启动场景，
    // 由开机自启 / 重连链路覆盖，不在这里兜（跨进程持久化改动更大，本项不做）。
    //
    // sentNotifs：本机「已经（或打算）让对端显示」的通知，id -> 载荷。
    //   未连接时也照写，握手后拿它当补发数据源 —— 这是断连期通知不再丢的关键。
    // mirrorShown：本机「当前正在显示」的对端镜像通知，id -> ts（ts 参与指纹，内容更新算新版本）。
    //   只由接收侧维护，回应 /sync/req 时用它算差集。

    /** 本机已发出 / 待发出的通知：id -> 载荷。 */
    private val sentNotifs = LinkedHashMap<String, NotifPayload>()

    /** 本机已显示的对端镜像通知：id -> ts。 */
    private val mirrorShown = LinkedHashMap<String, Long>()

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
        // 模块默认开关迁移必须最先跑：此时全新安装的 prefs 还是空的，能区分旧版升级。
        ctx.applicationContext.applyModuleDefaultsOnce(ModuleRegistry.FRESH_INSTALL_DISABLED_MODULES)
        NotifRenderer.ensureChannel(ctx.applicationContext)
        if (deviceId.isEmpty()) deviceId = hashDeviceId(ctx.applicationContext)
        // 媒体状态变了就往对端推（§5.8）。MediaBridge 只负责「读到状态」，推不推由这里判断。
        MediaBridge.onStateChanged = { s -> onLocalMediaChanged(s) }
        // 灵动岛/实时活动（v1.1-beta9）：把「正在控制的对端播放」镜像成本机媒体会话 + 媒体通知。
        // 澎湃 OS 的超级岛与 ColorOS 的媒体卡片都由系统自动接管这条通知，不需要任何厂商授权；
        // 不支持的系统只是多一条普通媒体通知（详见 MediaMirror 的类注释）。
        MediaMirror.install(ctx.applicationContext) { action ->
            appCtx?.let { sendMediaCmd(it, action) }
        }
    }

    private fun hashDeviceId(ctx: Context): String {
        val raw = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID) ?: "unknown"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }.take(16)
    }

    fun setState(s: LinkState, msg: String) {
        val prev = state
        state = s
        log(msg)
        // hello v4：断链 / 重连时丢弃未确认的握手暂存，避免旧 hello / 旧声明残留到下一次
        if (s != LinkState.CONNECTED) {
            pendingPeer = null
            localHelloClaims = null
        }
        // v1.1-beta8（阶段一第 3 项）：链路刚连上的瞬间是后台 bind 最容易放行的窗口
        // ——进程正被对端读写、系统刚处理完蓝牙回调，ColorOS 的 AppStartupManager
        // 对这种「活跃进程」通常不拦。借这个时机补一次监听器自愈，成本为零。
        if (s == LinkState.CONNECTED && prev != LinkState.CONNECTED) {
            com.duallink.app.notif.NotifGuard.kick("link_connected")
        }
        // 断链后撤掉媒体镜像（v1.1-beta9）：否则岛上会一直挂着一份「对端还在播」的冻结状态，
        // 用户点按也发不出去（sendMediaCmd 在非 CONNECTED 时直接返回 false）。
        // 同时清掉缓存的（对端）播放状态：下次连上要等对端重新上报，不能拿断链前的旧状态顶数。
        if (s != LinkState.CONNECTED && prev == LinkState.CONNECTED) {
            peerMedia = MediaState()
            appCtx?.let { MediaMirror.clear(it) }
            // 唤醒对端音乐软件：断链时在途请求不会有回执了，直接作废并给出明确结论；
            // 对端列表也一起清空（重连后握手完成会重发，免得按钮停留在过期列表上）
            peerWakeApps = emptyList()
            if (wakePendingId.isNotEmpty()) {
                wakePendingId = ""
                wakePendingLabel = ""
                setWakeStatus("链路已断开，唤醒请求未收到回执", -1)
            }
        }
        // 模块化 P-0/#17：链路状态变化要能被模块感知（例如电量看板连上后主动上报一次），
        // 但宿主不认识任何具体模块，只按 LinkEventAwareModule 接口广播。
        // 放在 state 已落定之后广播：模块回调里发帧才不会被 send() 的「未连接丢弃」挡掉。
        if ((s == LinkState.CONNECTED) != (prev == LinkState.CONNECTED)) {
            // #20：断开要带上「是不是用户自己点的」。主动断开不该触发防丢报警，
            // 否则每次手动断开都响一次，等于逼用户把这个功能关掉。
            val expectedByUser = s != LinkState.CONNECTED && userStopRequested
            // 敏感操作对端确认：链路断开时立刻让等待中的请求失败，不让界面干等 60s 超时
            GuardConfirm.onLinkStateChanged(s == LinkState.CONNECTED)
            // 蓝牙耳机流转同理：断链让进行中的流转立刻中止（发起端若已断开耳机则回滚重连）
            AudioHandover.onLinkStateChanged(s == LinkState.CONNECTED)
            ModuleRegistry.broadcastLinkState(s == LinkState.CONNECTED, expectedByUser)
            // 标记只用一次：它描述的是「这一次断开」。无论这次是不是主动断开，用完即清——
            // 连着清是为了处理「已经断开时又点了一次断开」的残留，否则那枚标记会一直挂着，
            // 把未来某次真正的意外断线误判成用户主动。
            userStopRequested = false
        }
    }

    /**
     * R5 日志隐私：出口统一脱敏。
     *
     * 放在 log() 出口而不是各个调用点，一是能兜住漏网的调用点（哪天忘包 shortId 也还有这一层），
     * 二是 logcat、环形缓冲、UI 面板用的是同一个字符串，改一处三处同时生效。
     * 只替换 deviceId 本体，不整行改写——排查时仍要能看出是「本机」还是「对端」。
     */
    private fun redact(msg: String): String {
        var out = msg
        val mine = deviceId
        if (mine.length > ID_MASK_KEEP) out = out.replace(mine, maskedId(mine))
        val peer = peerDeviceId
        if (peer.length > ID_MASK_KEEP) out = out.replace(peer, maskedId(peer))
        return out
    }

    /**
     * 对外统一的脱敏出口（模块化方案 §3 能力网关）。
     *
     * 模块侧不允许自己拼脱敏规则，一律把要留痕的文本交给这里，
     * 保证 logcat / 环形缓冲 / UI 面板看到的是同一套掩码口径。
     */
    fun redactForLog(text: String): String = redact(text)

    fun log(msg: String) {
        val safe = redact(msg)
        val line = "[${SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())}] $safe"
        Log.i(TAG, safe)
        synchronized(ring) {
            ring.addLast(line)
            while (ring.size > LOG_MAX) ring.removeFirst()
        }
        uiLog?.invoke(line)
    }

    fun logSnapshot(): List<String> = synchronized(ring) { ring.toList() }

    fun clearLog() = synchronized(ring) { ring.clear() }

    // ---------------------------------------------------------------- 握手

    /** 对端 deviceId 长度上限（K-02）。正常是本机哈希出的短串，这里留足余量。 */
    private const val MAX_DEVICE_ID_LEN = 128

    /** 短标识保留的字符数：6 位足够在日志里区分两台机器，又不足以还原出具体设备。 */
    private const val ID_MASK_KEEP = 6

    /**
     * R5：deviceId 只露前 6 位。
     *
     * 原来露 8 位。截图、商店图、README 配图都会把它带出去，落进图片就等于把对端身份永久留档，
     * 所以统一收到 6 位 + 省略号，主页「对端」行与日志共用这一个口径。
     */
    fun maskedId(id: String): String =
        if (id.length <= ID_MASK_KEEP) id else id.take(ID_MASK_KEEP) + "…"

    /** 日志 / 状态栏只露短标识，不写完整 deviceId（K-12）。 */
    private fun shortId(id: String): String = maskedId(id)

    /**
     * R5：蓝牙 MAC 同理，只留前三段（OUI 段，能看出厂商），设备序号段打点。
     * MAC 是硬件身份，截图外发等于把「这台机器」直接指出来。
     */
    fun maskedMac(mac: String): String {
        val parts = mac.split(":")
        return if (parts.size == 6) parts.take(3).joinToString(":") + ":••:••:••" else mac
    }

    /**
     * 解除对端绑定（换对端手机 / 对端恢复出厂时用）。
     *
     * 清信任列表、`lastPeerId`、`lastPeerMac`，三者缺一不可：只清信任列表时，
     * TOFU 分支会认为「历史对端不是这台」而继续拒绝新设备。
     * 断开方式按模式区分——服务端继续监听等新设备，客户端停止重连不再追旧机。
     */
    fun resetPeerBinding(ctx: Context) {
        ctx.resetPeerBinding()
        peerDeviceId = ""
        log("已解除对端绑定，下一台连接的设备会重新被信任")
        // #20：解绑是用户主动行为，随后的断开不该被防丢模块当成「人机分离」报警
        markUserStop()
        val s = session ?: return
        if (s.isServer) s.dropPeer("已解除对端绑定") else s.close()
    }

    /**
     * 准入判定 + 信任列表维护（K-01）。
     *
     * 规则：在集合内 → 直通；集合为空 → 按 TOFU 接纳，但历史 lastPeerId 存在且
     * 不是这台时拒绝，避免老用户升级后被陌生设备顶掉；集合非空且不含该 id → 拒绝。
     */
    /**
     * K-01 准入判定的**只读预检**（hello v4 拆分）：规则同 [admitPeer]，
     * 但不写信任列表 —— 在收到对端密钥确认帧前不允许把任何东西落盘。
     */
    private fun isPeerAdmissible(ctx: Context, pid: String): Boolean {
        val trusted = ctx.trustedPeerIds
        if (pid in trusted) return true
        val last = ctx.lastPeerId
        return !(trusted.isNotEmpty() || (last.isNotEmpty() && last != pid))
    }

    private fun admitPeer(ctx: Context, pid: String): Boolean {
        val trusted = ctx.trustedPeerIds
        if (pid in trusted) return true
        if (!isPeerAdmissible(ctx, pid)) return false
        ctx.trustedPeerIds = trusted + pid
        log("首次信任对端 ${shortId(pid)}")
        return true
    }

    /** 准入失败：把原因交给状态机（会进日志栏）后断开当前链路，监听 / 重连循环照常继续。 */
    private fun rejectPeer(reason: String) {
        // 不再单独 log(reason)：dropPeer 会把同一句 reason 写进状态并落到日志栏，
        // 之前两边都写，实测一次拒绝出现两条几乎一样的记录。
        log("若是刚换了手机，请在本机首页点「解除绑定」，再让新设备连")
        session?.dropPeer(reason)
    }

    /** 组 /hello：构造全部签名字段 → 身份私钥签名 → 编码 JSON（hello v4）。 */
    fun buildHello(ctx: Context): String {
        val s = session
        val nonce = s?.localSessionNonce.orEmpty()
        val ephSpki = s?.localEphemeralSpki ?: ByteArray(0)
        val identity = IdentityKeyStore.get()
        val idPubSpki = identity?.publicKeySpki ?: ByteArray(0)
        val claims = HandshakeCrypto.HelloClaims(
            version = HandshakeCrypto.HELLO_VERSION,
            deviceId = deviceId,
            nonce = nonce,
            ephSpki = ephSpki,
            idPubSpki = idPubSpki,
            role = ctx.role.name,
            enabled = ctx.mirrorEnabled,
            p2s = ctx.primaryToSecondary,
            s2p = ctx.secondaryToPrimary,
            mEnabled = ctx.mediaEnabled,
            mP2s = ctx.primaryControlsSecondary,
            mS2p = ctx.secondaryControlsPrimary,
            caps = "notif,media",
            ts = System.currentTimeMillis(),
        )
        // hello v4：身份私钥对**全部字段**签名（role / 开关与方向 / caps / ts 也在内），
        // 把「我是这个 deviceId」与本轮临时公钥、nonce 及全部握手参数绑在一起；
        // 任一项被中间人改掉都会让验签失败，不再只保护 deviceId / nonce / eph。
        val sig = if (identity != null && ephSpki.isNotEmpty() && nonce.isNotEmpty()) {
            runCatching {
                identity.sign(HandshakeCrypto.helloSignaturePayload(claims))
            }.onFailure {
                log("⚠️ hello 身份签名失败：${it.javaClass.simpleName}: ${it.message}")
            }.getOrNull()
        } else {
            null
        }
        if (identity == null || ephSpki.isEmpty() || sig == null) {
            log("⚠️ 身份密钥或临时密钥未就绪，hello 缺少 v4 字段（对端会拒连）")
        }
        localHelloClaims = claims
        return HandshakeCrypto.encodeHelloJson(claims, sig ?: ByteArray(0))
    }

    /**
     * 收到对端 /hello 原文（hello v4）。
     *
     * 这里只做「解析 + 验签 + 只读预检 + 密钥协商 + 入队确认帧」：对端信任写入、身份公钥 TOFU
     * 首次绑定、对端状态、角色让位与首次同步全部推迟到 [onHandshakeConfirmed]（收到对端
     * AEAD 认证确认帧之后）。重放旧 /hello 的攻击者拿不出确认帧，只能走到超时断开，
     * 不会产生信任落盘、角色改写或假连接状态。
     */
    fun onPeerHello(raw: String) {
        val parsed = HandshakeCrypto.parseHelloJson(raw)
        if (parsed == null) {
            rejectPeer("对端 /hello 缺字段或格式非法（可能双端版本不一致），已断开")
            return
        }
        val claims = parsed.claims
        if (claims.version != HandshakeCrypto.HELLO_VERSION) {
            rejectPeer(
                "对端 /hello 协议版本 v${claims.version} 不匹配（本端 v${HandshakeCrypto.HELLO_VERSION}，双端需同版本），已断开"
            )
            return
        }
        // K-02：deviceId 是传输角色协商的输入（§5.5 字典序），空串或超长会操纵角色让位
        val pid = claims.deviceId.trim()
        if (pid.isEmpty() || pid.length > MAX_DEVICE_ID_LEN) {
            rejectPeer("对端 deviceId 非法（${pid.length} 字符），已断开")
            return
        }
        // v1.1 B1：会话 nonce 必须存在且合法（32 位小写 hex）
        if (!SessionNonce.isValid(claims.nonce)) {
            rejectPeer("对端 /hello 缺少或非法的会话 nonce（旧版对端？v1.1 起双端需同版本），已断开")
            return
        }
        if (!HandshakeCrypto.isValidPublicKey(claims.ephSpki)) {
            rejectPeer("对端 /hello 缺少或非法的临时公钥 eph（旧版对端？协议 V3 起双端需同版本），已断开")
            return
        }
        if (!HandshakeCrypto.isValidPublicKey(claims.idPubSpki)) {
            rejectPeer("对端 /hello 缺少或非法的身份公钥 idPub，已断开")
            return
        }
        // hello v4：签名覆盖全部字段（v / deviceId / nonce / eph / idPub / role / 开关方向 / caps / ts）
        if (!HandshakeCrypto.verifyHelloSignature(claims, parsed.signature)) {
            rejectPeer("对端 /hello 身份签名校验失败（字段被篡改或对端身份密钥异常），已断开")
            return
        }
        // K-01：应用层准入只读预检（写信任列表留到密钥确认之后）
        val ctxChk = appCtx
        if (ctxChk != null && !isPeerAdmissible(ctxChk, pid)) {
            rejectPeer("未信任设备 ${shortId(pid)} 尝试连接，已拒绝")
            return
        }
        // V3 K-01 / K-02：身份公钥 TOFU 预检 —— 已绑定的 deviceId 必须出示同一把公钥；
        // 首次绑定同样推迟到密钥确认之后，防止随便一个 hello 就把空白设备的绑定占掉。
        if (ctxChk != null) {
            val boundB64 = ctxChk.peerIdentityKeys[pid]
            if (boundB64 != null) {
                val boundRaw = runCatching { Base64.getDecoder().decode(boundB64) }.getOrNull()
                if (boundRaw == null || !boundRaw.contentEquals(claims.idPubSpki)) {
                    rejectPeer("对端身份密钥与本机绑定不一致（换机 / 清数据 / 疑似中间人），已断开")
                    return
                }
            }
        }
        // 本端 hello 声明（buildHello 时生成）必须与本会话 nonce / 临时密钥一致
        val localClaims = localHelloClaims
        if (localClaims == null || localClaims.nonce != session?.localSessionNonce.orEmpty()) {
            rejectPeer("本端握手声明缺失或与会话不一致，已断开")
            return
        }
        // 密钥协商（ECDH + 全字段摘要 + HKDF）；成功后立刻在写队列入 /hs/confirm 确认帧
        val cryptoOk = session?.establishCrypto(localClaims, claims) == true
        if (!cryptoOk) {
            rejectPeer("会话密钥协商失败（ECDH 参数非法或本端密钥缺失），已断开")
            return
        }
        pendingPeer = PendingPeer(pid, claims)
        log("握手校验通过，等待对端加密确认…")
    }

    /**
     * 收到对端 `/hs/confirm` 后由传输层回调：对端已证明持有本会话密钥，这里才落定信任、
     * 对端状态、角色让位与首次同步。
     */
    fun onHandshakeConfirmed() {
        val pending = pendingPeer
        val ctx = appCtx
        if (pending == null || ctx == null) {
            log("⚠️ 握手确认到达但缺少待落定的对端 hello，忽略")
            return
        }
        val pid = pending.pid
        val claims = pending.claims
        pendingPeer = null
        // 到这里才真正写入信任列表 / 首次身份公钥绑定（预检已通过）
        if (!admitPeer(ctx, pid)) {
            rejectPeer("未信任设备 ${shortId(pid)} 尝试连接，已拒绝")
            return
        }
        val boundB64 = ctx.peerIdentityKeys[pid]
        if (boundB64 == null) {
            ctx.rememberPeerIdentityKey(pid, Base64.getEncoder().encodeToString(claims.idPubSpki))
            log("首次绑定对端身份密钥 ${IdentityKeys.shortFingerprint(claims.idPubSpki)}")
        } else {
            val boundRaw = runCatching { Base64.getDecoder().decode(boundB64) }.getOrNull()
            if (boundRaw == null || !boundRaw.contentEquals(claims.idPubSpki)) {
                rejectPeer("对端身份密钥与本机绑定不一致（换机 / 清数据 / 疑似中间人），已断开")
                return
            }
        }
        peerDeviceId = pid
        peerRole = claims.role
        peerEnabled = claims.enabled
        peerP2s = claims.p2s
        peerS2p = claims.s2p
        peerMediaEnabled = claims.mEnabled
        peerMediaP2s = claims.mP2s
        peerMediaS2p = claims.mS2p

        // 持久化对端 ID：下次开机自动重连时要用它算传输角色（方案 §5.5 字典序）
        if (peerDeviceId.isNotEmpty()) {
            ctx.lastPeerId = peerDeviceId
            // 对端设备名只在连接期取得到，握手完成时抄一份存下来：首页「对端绑定」卡片
            // 要显示「绑的是哪台」，否则只剩一串 deviceId，换过机的用户根本认不出。
            // 名字取不到时 safeName 会退回 MAC（含 5 个冒号），那种不算名字，不记。
            session?.peerDeviceName
                ?.takeIf { it.isNotEmpty() && it.count { c -> c == ':' } != 5 }
                ?.let { ctx.rememberPeerName(peerDeviceId, it) }
        }

        log("🤝 握手完成｜对端 ${peerDeviceId.ifEmpty { "?" }}｜身份 ${IdentityKeys.shortFingerprint(claims.idPubSpki)}｜角色 $peerRole｜方向 p2s=$peerP2s s2p=$peerS2p")

        if (peerRole == ctx.role.name) {
            // 角色撞车（两端都自认主力 / 都自认备用）时方向规则会退化成双向镜像。
            // 这里只让一方让位，用 deviceId 比较决定谁让：两边同时翻转的话翻完还是撞车，会来回抖。
            val iKeep = deviceId > peerDeviceId
            if (!iKeep && peerDeviceId.isNotEmpty()) {
                val occupied = ctx.role
                val mine = if (occupied == Role.PRIMARY) Role.SECONDARY else Role.PRIMARY
                ctx.role = mine
                log("⚠️ 两端角色撞车（都是${occupied.label}）——本机让位改为${mine.label}，并同步给对端")
                pushDirectionConfig(ctx)
                // 角色变了，本机能不能控对端音乐也可能变：按新角色重新对账媒体权限
                refreshMediaAccess()
            } else {
                log("⚠️ 两端角色相同（都是${ctx.role.label}）—— 等对端让位后再同步方向")
            }
        }
        // 握手完成时对端音乐控制总开关才落定（以及角色撞车让位可能改了本机角色），
        // 这里按最新配置对账一次本机媒体镜像权限，避免沿用握手前的旧判断。
        reconcileMediaAccess()
        // 两端规则不一致会出现「A 以为在镜像、B 静默丢弃」，必须显式报出来
        if (peerEnabled != ctx.mirrorEnabled) {
            log("⚠️ 镜像开关两端不一致：本机=${ctx.mirrorEnabled} 对端=$peerEnabled")
        }
        if (peerMediaEnabled != ctx.mediaEnabled) {
            log("⚠️ 音乐控制开关两端不一致：本机=${ctx.mediaEnabled} 对端=$peerMediaEnabled")
        }

        // 刚握手完，对端的 mini player 是空的 —— 主动补推一次本机状态，
        // 否则对端要等到「换歌/暂停」才会收到第一帧。
        MediaBridge.invalidate()
        onLocalMediaChanged(MediaBridge.snapshot(ctx))
        // 可被唤醒的音乐软件列表也在握手后互发一次（各端各自设置，对端收不到就画不出按钮）。
        pushMediaWakeConfig(ctx)

        // 握手完成 = 链路刚从「断」变「通」，断连窗口里攒下的通知与消除要在这一刻对账补发。
        // 放在媒体补推之后：媒体状态是「当前值」，早发晚发都能自愈；通知是「期间发生过的事件集」，
        // 越早对账越好，但两者都不阻塞对方。
        requestSync()
    }

    // ---------------------------------------------------------------- 收帧

    /**
     * 帧路由表（模块化方案 §3「帧路由表」/ §4 P-0）。
     *
     * 改造前是 `when (frame.path)` 硬分支：每加一个功能都得回来改这个 switch，内置功能与将来
     * 的模块挤在同一处代码里。改成 path → 处理函数 的表以后：
     * - 内置帧在本表静态登记，判定条件、日志文案、执行体与原分支逐条一致；
     * - 模块帧统一走 `/m/<moduleId>/<path>` 命名空间（见 [com.duallink.proto.Paths]），
     *   由 [ModuleRegistry] 分发，宿主不再为新增模块改这张表。
     * 未命中任何一处的路径仍打改造前那句「未处理的路径」日志。
     */
    private val frameRoutes: Map<String, (Frame) -> Unit> = linkedMapOf(
        Paths.NOTIF_POST to ::routeNotifPost,
        Paths.NOTIF_REMOVE to ::routeNotifRemove,
        Paths.NOTIF_DIR to ::routeNotifDir,
        Paths.MEDIA_CMD to ::routeMediaCmd,
        Paths.MEDIA_STATE to ::routeMediaState,
        Paths.MEDIA_DIR to ::routeMediaDir,
        Paths.MEDIA_WAKE to ::routeMediaWake,
        Paths.MEDIA_LAUNCH to ::routeMediaLaunch,
        Paths.MEDIA_LAUNCH_ACK to ::routeMediaLaunchAck,
        Paths.SYNC_REQ to ::routeSyncReq,
        Paths.SYNC_DATA to ::routeSyncData,
        // 敏感操作对端确认（找手机关闭 / 防丢关闭或改设置）：宿主级路由，不受模块启停影响
        Paths.GUARD_REQ to ::routeGuardReq,
        Paths.GUARD_RESP to ::routeGuardResp,
        // 蓝牙耳机流转（2026-12-27）：同样走宿主静态路由，流程内部自行校验模块启用与开关
        Paths.AUDIO_HANDOVER_REQ to ::routeAudioHandoverReq,
        Paths.AUDIO_HANDOVER_PULL to ::routeAudioHandoverPull,
        Paths.AUDIO_HANDOVER_ACK to ::routeAudioHandoverAck,
        Paths.AUDIO_HANDOVER_GO to ::routeAudioHandoverGo,
        Paths.AUDIO_HANDOVER_RESULT to ::routeAudioHandoverResult,
        // 耳机已连状态同步（2026-12-27）：两端互发本机当前已连的耳机，供主页音乐卡片判断显示方向
        Paths.AUDIO_STATE to ::routeAudioState,
        // `/clip/text` 已迁出静态表：静态表先于模块层分发，留在这里模块开关就管不到它。
        // 现由 ClipModule 的 legacyPaths 认领（与 #17 /battery 同一套做法）
    )

    fun onFrame(frame: Frame) {
        val handler = frameRoutes[frame.path]
        if (handler != null) {
            handler(frame)
            return
        }
        // 模块帧：/m/<moduleId>/<path>，/m/ 前缀由宿主保留，内置路径不会落到这里
        if (ModuleRegistry.dispatch(frame)) return
        // 历史内置路径（#17 /battery 这类「常量已定义、此前无人接」的隐形状）
        // 由声明了 legacyPaths 的模块接管，权限/防重放已在这一帧进 dispatch 前过完
        if (ModuleRegistry.dispatchLegacy(frame)) return
        log("未处理的路径：${frame.path}（${frame.body.size}B）")
    }

    /** `/guard/req`：对端请求本机确认一项敏感操作。 */
    private fun routeGuardReq(frame: Frame) {
        GuardConfirm.onRequest(frame.bodyText())
    }

    /** `/guard/resp`：对端回复了本机发起的确认请求。 */
    private fun routeGuardResp(frame: Frame) {
        GuardConfirm.onResponse(frame.bodyText())
    }

    /** `/audio/handover/req`：对端请求把耳机切到本机（本机弹确认）。 */
    private fun routeAudioHandoverReq(frame: Frame) {
        AudioHandover.onReq(frame.bodyText())
    }

    /** `/audio/handover/pull`：对端请求把本机连着的耳机拉到它那边（本机作为持有方确认并释放）。 */
    private fun routeAudioHandoverPull(frame: Frame) {
        AudioHandover.onPull(frame.bodyText())
    }

    /** `/audio/handover/ack`：对端回复了本机的耳机流转请求（允许 / 拒绝）。 */
    private fun routeAudioHandoverAck(frame: Frame) {
        AudioHandover.onAck(frame.bodyText())
    }

    /** `/audio/handover/go`：对端已释放耳机，本机可以开始连接。 */
    private fun routeAudioHandoverGo(frame: Frame) {
        AudioHandover.onGo(frame.bodyText())
    }

    /** `/audio/handover/result`：对端回执耳机接管结果。 */
    private fun routeAudioHandoverResult(frame: Frame) {
        AudioHandover.onResult(frame.bodyText())
    }

    /** `/audio/state`：对端同步它当前 A2DP 已连接的耳机列表。 */
    private fun routeAudioState(frame: Frame) {
        AudioHandover.onState(frame.bodyText())
    }

    /** 原 when 分支 [Paths.NOTIF_POST]；提前 return 只结束本帧处理，语义与原分支一致。 */
    private fun routeNotifPost(frame: Frame) {
        val payload = runCatching { NotifPayload.fromJson(frame.bodyText()) }.getOrElse {
            log("通知帧解析失败：${it.message}")
            return
        }
        handleIncomingNotification(payload)
    }

    /** 原 when 分支 [Paths.NOTIF_REMOVE]；提前 return 只结束本帧处理，语义与原分支一致。 */
    private fun routeNotifRemove(frame: Frame) {
        val payload = runCatching { NotifPayload.fromJson(frame.bodyText()) }.getOrElse {
            log("消除帧解析失败：${it.message}")
            return
        }
        val ctx = appCtx
        if (ctx != null) {
            // 消除是幂等操作，故意不进去重表：同一帧重传时 cancel 两次无害，
            // 进了去重表反而会在「post 后紧跟 remove」的快节奏下误伤
            NotifRenderer.cancel(ctx, payload)
            // 对账表同步记账：本机不再显示这条，下一次 /sync/req 才不会把它当成
            // 「已显示」而拒绝补发。
            synchronized(mirrorShown) { mirrorShown.remove(payload.id) }
            log("← 对端已划掉 ${payload.app}：${payload.title}")
        }
    }

    /** 原 when 分支 [Paths.NOTIF_DIR]；提前 return 只结束本帧处理，语义与原分支一致。 */
    private fun routeNotifDir(frame: Frame) {
        // 主副角色 + 同步方向是**一对关系**（同一时刻只能一端当主力），所以和音乐控制
        // 方向一样直接采纳对端的配置，而不是两端各存一份、各按自己那份判断——否则会
        // 出现「A 以为在镜像、B 静默丢弃」，用户在界面上还完全看不出原因。
        //
        // 注意：**只同步角色和方向，不同步总开关**。总开关是「这台机要不要参与镜像」，
        // 属于本机意愿，被对端强行打开会很唐突（和 /media/dir 的处理保持一致）。
        //
        // K-03（v1.1-beta8）两道收口：
        // 1. 本机镜像总开关关闭时整帧不采纳。否则对端可以先把方向拨到「双向」，
        //    再靠 /notif/post 把本机通知拉走——总开关本该是这一层的闸门。
        // 2. 角色不再由对端静默翻转。角色既是本机意愿，又是 /media/cmd 授权判据
        //    （[peerMayControlMe]）的输入，被对端改写等于让它自己把权限门打开。
        //    撞车让位只在握手阶段按 deviceId 字典序做一次（见 onPeerHello）。
        val m = runCatching { JsonFlat.decode(frame.bodyText()) }.getOrNull()
        if (m == null) {
            log("同步方向配置解析失败：${frame.bodyText()}")
            return
        }
        val ctx = appCtx ?: return
        if (!ctx.mirrorEnabled) {
            log("镜像已关闭，忽略对端方向同步（K-03）")
            return
        }
        val p = m["p2s"] as? Boolean ?: ctx.primaryToSecondary
        val s = m["s2p"] as? Boolean ?: ctx.secondaryToPrimary
        // 对端角色只做记录和冲突提示，不改本机角色。
        val remoteRole = (m["role"] as? String)?.let { r ->
            runCatching { Role.valueOf(r) }.getOrNull()
        }
        if (remoteRole != null) {
            peerRole = remoteRole.name
            if (ctx.role == remoteRole) {
                log(
                    "⚠️ 对端声称与本体同为${remoteRole.label}——本机角色保持${ctx.role.label}，" +
                        "不按对端帧改写（K-03）"
                )
            }
        }
        // 先写预设再写两个开关：mirrorPreset 的 setter 会顺带写 p2s/s2p，
        // 反过来的顺序会把对端传过来的自定义方向覆盖掉
        ctx.mirrorPreset = switchesToPreset(p, s)
        ctx.primaryToSecondary = p
        ctx.secondaryToPrimary = s
        // 来源标记：界面上要标「由对端同步」，不能伪装成本机手动设置。
        ctx.directionSource = DIRECTION_SOURCE_PEER
        log("已采纳对端同步方向（来源=对端）：主力→备用=$p 备用→主力=$s")
        // #21：方向变了，「本机是否在往外镜像」可能跟着变，让关心的模块重算一次。
        ModuleRegistry.broadcastMirrorConfigChanged()
    }

    /** 原 when 分支 [Paths.MEDIA_CMD]；提前 return 只结束本帧处理，语义与原分支一致。 */
    private fun routeMediaCmd(frame: Frame) {
        val cmd = runCatching { MediaCmd.fromJson(frame.bodyText()) }.getOrElse {
            log("媒体指令解析失败：${it.message}")
            return
        }
        handleIncomingMediaCmd(cmd)
    }

    /** 原 when 分支 [Paths.MEDIA_STATE]；提前 return 只结束本帧处理，语义与原分支一致。 */
    private fun routeMediaState(frame: Frame) {
        val s = runCatching { MediaState.fromJson(frame.bodyText()) }.getOrElse {
            log("媒体状态解析失败：${it.message}")
            return
        }
        // 权限闸：本机当前不允许控制对端音乐时，既不能把对端状态当成「可控制的播放态」展示，
        // 更不能挂进本机媒体会话（否则本机控制中心/状态栏/锁屏会锁在「对端正在播放」，
        // 连本机自己的播放器都被抢走媒体焦点）。旧状态残留也要顺手清掉。
        if (!canControlPeerMediaNow()) {
            val hadStale = peerMedia.hasSession || peerMedia.playing || peerMedia.vol >= 0
            peerMedia = MediaState()
            appCtx?.let { MediaMirror.clear(it) }
            if (hadStale) log("本机未获准控制对端音乐，已丢弃对端播放状态并清除本地媒体镜像")
            return
        }
        peerMedia = s
        // 镜像到本机媒体会话：能上岛的系统（澎湃 OS）自己会把这条媒体通知渲染成超级岛，
        // ColorOS 则落到控制中心/锁屏的媒体卡片。能不能上岛由系统决定，这里只把状态摆正。
        // 对端没有播放会话时 sync 内部会走 clear，不会留一条空壳通知。
        appCtx?.let { MediaMirror.sync(it, s) }
        log(
            "← 对端播放：${if (s.playing) "▶" else "⏸"} " +
                (if (s.hasSession) "${s.title.ifEmpty { s.app }} — ${s.artist}" else "（无播放会话）") +
                if (s.vol >= 0) "｜音量 ${s.vol}%" else "｜音量未上报"
        )
    }

    /** 原 when 分支 [Paths.MEDIA_DIR]；提前 return 只结束本帧处理，语义与原分支一致。 */
    private fun routeMediaDir(frame: Frame) {
        // 音乐控制的方向是**一对关系**（「主力能控备用」），不是各管各的。
        // 如果两端各存一份、又都按自己那份判断，就会出现「A 以为能控、B 拒收」
        // 且用户完全看不出原因。所以这里直接采纳对端的配置。
        //
        // 注意：**只同步方向，不同步总开关**。总开关表达的是「这台机要不要参与音乐控制」，
        // 属于本机意愿，被对端强行打开会很唐突。
        //
        // K-04（v1.1-beta8）：本机音乐控制总开关关闭时整帧不采纳方向。
        // 这是 /media/cmd 授权链的第一道闸——[peerMayControlMe] 的第一个入参就是
        // mediaEnabled，若允许对端在本机关闭时把方向拨开，第二道闸就形同虚设。
        val m = runCatching { JsonFlat.decode(frame.bodyText()) }.getOrNull()
        if (m == null) {
            log("音乐控制配置解析失败：${frame.bodyText()}")
            return
        }
        val ctx = appCtx ?: return
        val e = m["enabled"] as? Boolean ?: ctx.mediaEnabled
        val p = m["p2s"] as? Boolean ?: ctx.primaryControlsSecondary
        val s = m["s2p"] as? Boolean ?: ctx.secondaryControlsPrimary
        if (!ctx.mediaEnabled) {
            // 对端状态照记（界面要显示对端开没开），但本机方向一律不动。
            peerMediaEnabled = e
            peerMediaP2s = p
            peerMediaS2p = s
            log("音乐控制已关闭，忽略对端方向同步（K-04）")
            // 本机开关关着，对端状态与本地镜像都不能留
            reconcileMediaAccess()
            return
        }
        peerMediaEnabled = e
        peerMediaP2s = p
        peerMediaS2p = s
        ctx.primaryControlsSecondary = p
        ctx.secondaryControlsPrimary = s
        ctx.mediaPreset = mediaSwitchesToPreset(p, s)
        // 来源标记：界面要标「由对端同步」。
        ctx.mediaDirectionSource = DIRECTION_SOURCE_PEER
        log("已采纳对端的音乐控制方向（来源=对端）：主力控备用=$p 备用控主力=$s")
        // 方向或对端开关可能刚变：允许则补推一次本机状态，不允许则撤掉镜像与旧状态
        refreshMediaAccess()
    }

    // ---------------------------------------------------------------- 唤醒对端音乐软件（2026-12-27）

    /**
     * `/media/wake`：对端同步来的「对端允许被唤醒的音乐软件」列表。
     *
     * 列表只用于本机卡片画按钮，清洗后存到 [peerWakeApps]；对端不能借此改本机列表。
     * 协议里也带了 ts（仅诊断用），列表不做新旧合并——对端发来的就是它当前的配置，收到即覆盖。
     */
    private fun routeMediaWake(frame: Frame) {
        val list = runCatching { MediaWakeList.fromJson(frame.bodyText()) }.getOrElse {
            log("对端唤醒列表解析失败：${it.message}")
            return
        }
        val apps = sanitizeWakeApps(list.apps)
        if (apps == peerWakeApps) return
        peerWakeApps = apps
        log(
            if (apps.isEmpty()) "← 对端可被唤醒的应用列表已清空"
            else "← 对端可被唤醒的应用列表已更新：${wakeListLabel(apps)}"
        )
    }

    /**
     * `/media/launch`：对端请求本机把「它按钮对应的那个应用」拉到前台。
     *
     * 授权链与 `/media/cmd` 完全一致（[peerMayControlMe]），并且**只允许启动本机自己列表里的包**
     * （[mediaWakeRejectReason]：对端不能借这个帧启动任意应用）；结果经 `/media/launch/ack` 回执。
     */
    private fun routeMediaLaunch(frame: Frame) {
        val ctx = appCtx ?: return
        val req = runCatching { MediaLaunchReq.fromJson(frame.bodyText()) }.getOrElse {
            log("唤醒请求解析失败：${it.message}")
            return
        }
        val id = req.id.trim().take(MEDIA_LAUNCH_ID_MAX)
        if (id.isEmpty()) {
            log("唤醒请求缺少 id，已忽略")
            return
        }
        val mine = ctx.mediaWakeApps
        val peerAllowed = peerMayControlMe(
            ctx.role, ctx.mediaEnabled,
            ctx.primaryControlsSecondary, ctx.secondaryControlsPrimary
        )
        val reject = mediaWakeRejectReason(req.pkg, mine.map { it.pkg }, peerAllowed)
        if (reject != null) {
            log("拒绝对端唤醒请求：${reject.reason}")
            sendWakeAck(id, false, reject.reason)
            return
        }
        val pkg = req.pkg.trim()
        val fallbackApp = mine.firstOrNull { it.pkg == pkg }?.app.orEmpty()

        // ---- 熄屏 / 锁屏分支（2026-12-27 实测）----
        // 普通 startActivity 在熄屏时就算被 ROM 放行，也只是把任务切到锁屏后面、屏幕不会亮
        // （实测 mWakefulness 仍 Dozing，用户什么都看不到）；改发全屏通知，由系统亮屏并在
        // 锁屏上层拉起目标应用（与闹钟 / 来电同通道）。放在 BAL 预检之前：FSI 由系统发起，
        // 不依赖「显示在其他应用的上层」。
        val power = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val keyguard = ctx.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val screenOffOrLocked = power?.isInteractive == false || keyguard?.isKeyguardLocked == true
        if (screenOffOrLocked) {
            // 小米系「锁屏显示」（MIUIOP 10020）：缺它系统直接以 KeyguardLocked 拦掉
            if (OverlayAccess.isMiuiFamily() && OverlayAccess.miuiOpAllowed(ctx, 10020) == false) {
                val why = "本机未允许「锁屏显示」，锁屏时无法唤醒"
                log("✗ $why")
                sendWakeAck(id, false, why)
                return
            }
            val target = MediaWake.launchIntent(ctx, pkg)
            if (target == null) {
                log("对端请求唤醒 $pkg，但本机未安装或不可启动")
                sendWakeAck(id, false, "本机未安装该应用")
                return
            }
            val label = MediaWake.resolveLabel(ctx, pkg, fallbackApp).ifEmpty { pkg }
            // 多层兜底覆盖各 ROM（2026-12-27 实测）：
            //   ① 唤醒锁 ACQUIRE_CAUSES_WAKEUP 点亮屏幕——ColorOS 17 实测 FSI 不亮屏，靠它亮；
            //   ② 全屏通知——HyperOS 4.0 实测由系统亮屏并在锁屏上层拉起目标应用；
            //   ③ 直接 startActivity——屏幕亮起后把目标应用放到锁屏下层，解锁即见。
            //      锁屏时进程算后台，startActivity 会被 BAL 静默拦下（不抛异常），所以只有持有
            //      「显示在其他应用的上层」豁免时才把它计入成功；小米系 10020 上面已校验过。
            WakeAlert.wakeUpScreen(ctx)
            val fsi = WakeAlert.launch(ctx, target, label)
            val canDirectStart = OverlayAccess.isGranted(ctx)
            if (canDirectStart) runCatching { ctx.startActivity(target) }
            if (fsi || canDirectStart) {
                log(
                    if (fsi) "🌙 已用全屏通知唤醒「$label」（熄屏/锁屏）"
                    else "🌙 已亮屏并拉起「$label」（熄屏/锁屏，FSI 不可用，走悬浮窗豁免）"
                )
                sendWakeAck(id, true, "")
                mediaHandler.postDelayed({
                    MediaBridge.refresh()
                    refreshMediaState()
                }, 1500)
                mediaHandler.postDelayed({
                    MediaBridge.refresh()
                    refreshMediaState()
                }, 3000)
            } else {
                val why = "本机熄屏且未开启「全屏通知」权限，无法拉起应用（已尝试亮屏）"
                log("✗ $why")
                sendWakeAck(id, false, why)
            }
            return
        }

        // ---- 后台启动限制预检（2026-12-27 实测，见 CHANGES「已知限制与权限」）----
        // 本机 DualLink 没有可见界面时，系统会用 BAL 把 startActivity 静默拦下（**不抛异常**），
        // 若照常回执 ok 会让对端误以为唤醒成功；这里先按已知的两道门判一次，被拦就回明确原因。
        //   ① 所有 ROM：需要「显示在其他应用的上层」（SYSTEM_ALERT_WINDOW）——Android BAL 门槛；
        //   ② 小米 / HyperOS：还需要 MIUI 私有的「后台弹出界面」（MIUIOP 10021）。
        if (!isAppVisible()) {
            if (!OverlayAccess.isGranted(ctx)) {
                val why = "本机 DualLink 在后台且未开启「显示在其他应用的上层」，已被系统拦截"
                log("✗ $why")
                sendWakeAck(id, false, why)
                return
            }
            when (OverlayAccess.backgroundStartAllowed(ctx)) {
                false -> {
                    val why = "本机未允许「后台弹出界面」，已被 HyperOS 拦截"
                    log("✗ $why")
                    sendWakeAck(id, false, why)
                    return
                }
                null -> if (OverlayAccess.isMiuiFamily()) {
                    log("（小米系「后台弹出界面」状态读不到，仍尝试唤醒；若未放行会被系统静默拦截）")
                }
                true -> Unit
            }
        }
        when (val r = MediaWake.launch(ctx, pkg)) {
            is MediaWake.LaunchResult.Ok -> {
                log("🔔 已按对端请求唤醒「${MediaWake.resolveLabel(ctx, pkg, fallbackApp)}」")
                sendWakeAck(id, true, "")
                // 等音乐软件把 MediaSession 建起来再补推一次状态：MediaBridge 的会话监听通常会自动推，
                // 但有的播放器建会话比 Activity 起来晚 1~2 秒，这里两次兜底（refresh 重新挑会话 + 强制重推）。
                mediaHandler.postDelayed({
                    MediaBridge.refresh()
                    refreshMediaState()
                }, 1200)
                mediaHandler.postDelayed({
                    MediaBridge.refresh()
                    refreshMediaState()
                }, 2500)
            }
            is MediaWake.LaunchResult.NotInstalled -> {
                log("对端请求唤醒 $pkg，但本机未安装或不可启动")
                sendWakeAck(id, false, "本机未安装该应用")
            }
            is MediaWake.LaunchResult.Failed -> {
                log("对端请求唤醒 $pkg 失败：${r.detail}")
                sendWakeAck(id, false, "启动失败：${r.detail}")
            }
        }
    }

    /** `/media/launch/ack`：对端对唤醒请求的回执（只认当前在途的那一个 id）。 */
    private fun routeMediaLaunchAck(frame: Frame) {
        val ack = runCatching { MediaLaunchAck.fromJson(frame.bodyText()) }.getOrElse {
            log("唤醒回执解析失败：${it.message}")
            return
        }
        if (ack.id.isEmpty() || ack.id != wakePendingId) {
            log("收到过期或未知的唤醒回执，已忽略")
            return
        }
        wakePendingId = ""
        val name = wakePendingLabel.ifEmpty { "目标音乐软件" }
        wakePendingLabel = ""
        if (ack.ok) {
            setWakeStatus("✅ 已唤醒对端「$name」", 1)
            log("← 对端已唤醒「$name」")
        } else {
            val why = ack.reason.trim().ifEmpty { "对端未说明原因" }
            setWakeStatus("❌ 唤醒失败：$why", -1)
            log("← 对端唤醒失败：$why")
        }
    }

    private fun sendWakeAck(id: String, ok: Boolean, reason: String) {
        val body = MediaLaunchAck(
            id = id,
            ok = ok,
            reason = reason.take(MEDIA_LAUNCH_REASON_MAX),
        ).toJson()
        session?.sendText(Paths.MEDIA_LAUNCH_ACK, body)
    }

    private fun setWakeStatus(text: String, tone: Int) {
        wakeStatus = text
        wakeStatusTone = tone
    }

    /**
     * 本进程当前是否有可见界面（有 = 前台启动不受后台启动限制，唤醒无需额外权限）。
     *
     * 用 [ActivityManager.getMyMemoryState] 读自己的进程状态，只有 FOREGROUND（有聚焦页面）或
     * VISIBLE（分屏等可见但未聚焦）才算可见。注意 [ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE]
     * 的数值（125）比 IMPORTANCE_VISIBLE（200）还小，不能写成 `importance <= VISIBLE`，
     * 否则「只有前台服务、页面在后台」会被误判成可见（2026-12-27 实测踩过）。
     * 读不到时按「可见」处理，宁可照常尝试也不误拦。
     */
    private fun isAppVisible(): Boolean = runCatching {
        val info = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(info)
        val imp = info.importance
        imp == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND ||
            imp == ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
    }.getOrDefault(true)

    /** 日志里展示唤醒列表：`应用名（包名）` 顿号分隔，没有展示名时退回包名。 */
    private fun wakeListLabel(apps: List<MediaWakeApp>): String =
        apps.joinToString("、") { a ->
            val app = a.app.trim()
            if (app.isEmpty()) a.pkg else "$app（${a.pkg}）"
        }

    /** 原 when 分支 [Paths.SYNC_REQ]；提前 return 只结束本帧处理，语义与原分支一致。 */
    private fun routeSyncReq(frame: Frame) {
        // ---- 对账补发（阶段三 #8）----
        // 两端结构对称：谁先连上谁发 req，收到 req 的一方回 data。
        handleSyncReq(frame.bodyText())
    }

    /** 原 when 分支 [Paths.SYNC_DATA]；提前 return 只结束本帧处理，语义与原分支一致。 */
    private fun routeSyncData(frame: Frame) {
        handleSyncData(frame.bodyText())
    }

    // `/clip/text` 的处理函数已整体迁入 ClipModule.frames()（解析逻辑逐行照搬）：
    // 留在宿主的后果是「模块停用后对端帧仍会被处理」，等于开关失效。
    // 该路径的语义：默认收到即写入本机剪贴板（凭据过滤与 TTL 拒收不放开，命中只挂「未写入」
    // 提示）；设置里关掉「收到对端剪贴板立即写入」后退回「挂待确认通知，用户点一下才写」。
    // 注：v1.1 按用户决策，凭据过滤默认关闭、自动写入保持默认开启，用户在设置里可自行开关。

    // ---------------------------------------------------------------- 模块宿主视图

    /**
     * 模块宿主视图（模块化方案 §3）。
     *
     * 模块只允许通过它发帧、打日志、查能力，不直接摸 LinkHub 的内部状态——
     * 否则「模块可整体摘除」这个前提就不成立。
     */
    private val moduleHost: ModuleHost = object : ModuleHost {
        override val context: Context? get() = appCtx
        override val capabilities: CapabilityGateway get() = CapabilityGateway
        override val isConnected: Boolean get() = state == LinkState.CONNECTED
        override fun log(msg: String) = this@LinkHub.log(msg)
        override fun send(path: String, body: ByteArray) {
            session?.send(path, body)
        }
    }

    init {
        // P-0：先把宿主视图挂上、内置模块登记进注册表。模块帧路由当前为空（P-1 起逐个迁入），
        // 因此路由行为与改造前完全一致。
        ModuleRegistry.bindHost(moduleHost)
        ModuleRegistry.installBuiltins()
    }

    private fun handleIncomingNotification(p: NotifPayload) {
        val key = p.dedupKey()
        synchronized(dedup) {
            if (!dedup.add(key)) {
                log("重复通知，丢弃：${p.app} / ${p.title}")
                return
            }
            while (dedup.size > DEDUP_MAX) dedup.remove(dedup.first())
        }

        val ctx = appCtx ?: return
        if (!ctx.mirrorEnabled) {
            log("镜像已关闭，丢弃：${p.app} / ${p.title}")
            return
        }

        NotifRenderer.post(ctx, p)
        // 对账表：记住「本机现在正显示这条对端的通知」。
        // id 当 key（同一通知被更新时 id 不变、ts 变），ts 参与指纹用于识别「内容更新」。
        synchronized(mirrorShown) {
            mirrorShown.remove(p.id)
            mirrorShown[p.id] = p.ts
            while (mirrorShown.size > SYNC_MAX) {
                val oldest = mirrorShown.keys.first()
                mirrorShown.remove(oldest)
            }
        }
        log("← 收到通知 ${p.app}：${p.title}｜${p.text.take(20)}")
    }

    // ---------------------------------------------------------------- 发帧

    /**
     * NotificationListenerService 抓到通知后调这里。
     *
     * [p] 可以是只含基础字段的轻量载荷；方向、白名单都通过后才会调用 [enrich] 补齐
     * 耗时字段（会话头像 / 来源 App 图标）并继续记账、发送。这样被过滤掉的通知
     * 不会在图标截取与 WebP 编码上白耗 CPU。
     *
     * @return 通过过滤并完成 enrich 的最终载荷；被方向或白名单拦下时返回 null
     */
    fun onLocalNotification(
        p: NotifPayload,
        enrich: (NotifPayload) -> NotifPayload = { it },
    ): NotifPayload? {
        lastNotifAt = System.currentTimeMillis()
        val ctx = appCtx ?: return null
        val role = ctx.role
        val enabled = ctx.mirrorEnabled
        val p2s = ctx.primaryToSecondary
        val s2p = ctx.secondaryToPrimary

        // 诊断锚点（v1.1-beta6）：这一行是「通知监听器是否真的抓到了这条通知」的唯一证据。
        // logcat 里没有它，说明根本没走到这里（通知使用权没给 / 监听服务被杀 / 被 buildPayload 过滤）。
        Log.d(TAG, "收到本机通知 pkg=${p.pkg} app=${p.app}")

        if (!shouldSendNotification(role, enabled, p2s, s2p)) {
            // 早退原因必须打全：镜像总开关、角色、两个方向开关，缺一个就会让用户误判成白名单失效
            Log.d(
                TAG,
                "方向不允许，跳过：${p.app} pkg=${p.pkg} role=${role.name} " +
                    "mirror=$enabled p2s=$p2s s2p=$s2p"
            )
            return null
        }

        // ---- 消息同步白名单（v1.1-beta5）----
        // 这里是「一条通知从收到到发出」唯一的收口点：NotifListenerService 组好帧后
        // 只会走 onLocalNotification，真正的发帧就在下面一行 sendText。
        // 放在方向判断之后：方向不允许时连"该不该发"都不用问，日志也不会被白名单刷屏。
        // 消除帧（onLocalNotificationRemoved）**不过滤**：对端 cancel 是幂等的，
        // 且没发出去过的通知对端本来就没有，改了反而会动到既有的消除同步逻辑。
        if (ctx.notifWhitelistEnabled) {
            // 每次都重新读 Prefs，不吃快照：UI 侧刚勾完立刻发通知也能拿到最新集合
            val wl = ctx.notifWhitelist
            val hit = p.pkg in wl
            val shown = if (wl.size <= WL_LOG_MAX) {
                wl.sorted().joinToString(",")
            } else {
                wl.sorted().take(WL_LOG_MAX).joinToString(",") + ",...(共 ${wl.size} 个)"
            }
            // v1.1-beta6 诊断日志：无论命中与否都打一行，
            // 一眼就能区分「UI 没勾上 / 集合没落盘」「包名对不上」「白名单根本没生效」
            log("白名单检查 pkg=${p.pkg} 命中=$hit 集合=${if (wl.isEmpty()) "(空)" else shown}")
            if (!hit) {
                log("应用 ${p.pkg} 不在消息同步白名单，跳过镜像")
                return null
            }
        }

        // 过滤已通过：此时才补齐耗时字段（头像截取 / 图标编码），再记账发帧。
        val full = enrich(p)

        // #8：先记账、再判连接。断连期的通知发不出去，但「对端应当显示这条」这件事依然成立，
        // 握手后由 /sync/req + /sync/data 补发。这里是「断连窗口期通知不再丢」的唯一收口。
        rememberSent(full)

        if (state != LinkState.CONNECTED) {
            Log.d(TAG, "未连接，跳过：${full.app}")
            log("未连接，已记入待补发：${full.app} / ${full.title}")
            return full
        }

        val s = session
        if (s == null) {
            // v1.1-beta6 修正：这里原本是 session?.sendText(...) 后无条件打「发出通知」，
            // 连接状态已 CONNECTED 但 session 还没挂上时会打出「发出去了」的假日志 ——
            // 排查时会被误导成「对端没渲染」。现在会话为空直接记录真实原因。
            log("会话为空，通知未发出（已记入待补发）：${full.app} pkg=${full.pkg}")
            return full
        }
        s.sendText(Paths.NOTIF_POST, full.toJson())
        log("→ 发出通知 ${full.app}：${full.title}｜${full.text.take(20)}")
        return full
    }

    /**
     * 本机通知被划掉后由 [com.duallink.app.notif.NotifListenerService] 调这里，
     * 把消除同步给对端（方案 §5.2 的 /notif/remove）。
     *
     * 判据和 [onLocalNotification] 完全一致：同方向才发、未连接跳过。
     * 断连期间的消除不必单独发历史 remove 帧：本机划掉即从 sentNotifs 里销账，
     * 重连后对端的 /sync/req 会发现「它显示着、本机账本里没有」而自行清掉（见 [handleSyncReq]）。
     */
    fun onLocalNotificationRemoved(p: NotifPayload) {
        lastNotifAt = System.currentTimeMillis()
        // 先销账：不管这条链路通不通，本机都不再需要它出现在对端了。
        forgetSent(p.id)
        val ctx = appCtx ?: return
        if (!shouldSendNotification(ctx.role, ctx.mirrorEnabled, ctx.primaryToSecondary, ctx.secondaryToPrimary)) {
            Log.d(TAG, "方向不允许，跳过消除：${p.app}")
            return
        }
        if (state != LinkState.CONNECTED) {
            Log.d(TAG, "未连接，跳过消除：${p.app}")
            log("未连接，消除已销账（重连后对账清对端残留）：${p.app}")
            return
        }
        session?.sendText(Paths.NOTIF_REMOVE, p.toJson())
        log("→ 同步消除 ${p.app}：${p.title}")
    }

    // ---------------------------------------------------------------- 对账补发（阶段三 #8）

    /**
     * 通知指纹。
     *
     * 对账只需要「两端说的是不是同一条同一版本」，不需要传 id 本体：
     * id 里可能带 `|`、`,`、空格（QQ / 微信的 notification key 就长这样），直接拼进 body 很难定界。
     * ts 一起参与哈希，所以「同一通知被更新」（id 不变、ts 变）会算成不同指纹，
     * 对端据此走一次正常的 post 覆盖，而不是被当成「已有」跳过。
     *
     * 用 CRC32 而非 hashCode：碰撞概率更低，8 位定长便于日志肉眼比对。
     */
    private fun fp(id: String, ts: Long): String {
        val c = CRC32()
        c.update("$id\u0001$ts".toByteArray())
        return "%08x".format(c.value)
    }

    /** `fp,fp,fp` -> 集合；空串按空集算（两端都是空账本时不至于解析失败）。 */
    private fun parseFpList(s: String): Set<String> =
        if (s.isEmpty()) emptySet() else s.split(',').filter { it.isNotEmpty() }.toSet()

    /** 记账：本机希望对端显示这条（连接与否都记，断连补发靠它）。 */
    private fun rememberSent(p: NotifPayload) {
        synchronized(sentNotifs) {
            // 先删后插：同一 id 更新时挪到队尾，淘汰时优先丢的是最久没动过的那条
            sentNotifs.remove(p.id)
            sentNotifs[p.id] = p
            while (sentNotifs.size > SYNC_MAX) sentNotifs.remove(sentNotifs.keys.first())
        }
    }

    /** 销账：本机已划掉，对端不该再留着。 */
    private fun forgetSent(id: String) {
        synchronized(sentNotifs) { sentNotifs.remove(id) }
    }

    /** 握手完成后发起对账：把「本机认为对端应显示什么」的摘要发过去。 */
    private fun requestSync() {
        if (state != LinkState.CONNECTED) return
        val s = session ?: return
        val snapshot = synchronized(sentNotifs) { sentNotifs.map { fp(it.key, it.value.ts) } }
        val body = JsonFlat.encode(
            linkedMapOf(
                "v" to 1,
                "n" to snapshot.size,
                "d" to snapshot.joinToString(","),
            )
        )
        s.sendText(Paths.SYNC_REQ, body)
        log("发起通知对账：本端记录 ${snapshot.size} 条")
    }

    /**
     * 收到对端的对账请求：本端是「接收侧」，手里有 mirrorShown（真的显示着什么）。
     *
     * 两个方向的差都要处理：
     * 1. 本机显示着、对端账本里没有 → 对端早就划掉了（消除帧在断连期丢了），本地撤掉；
     * 2. 对端账本里有、本机没显示 → 回 /sync/data 的 need 让对端补发。
     *
     * 只做差集、不重放历史帧：重放会让「期间又被划掉的通知」复活，状态对账不会。
     */
    private fun handleSyncReq(body: String) {
        val m = runCatching { JsonFlat.decode(body) }.getOrNull()
        if (m == null) {
            log("对账请求解析失败：$body")
            return
        }
        val remote = parseFpList((m["d"] as? String).orEmpty())
        val ctx = appCtx ?: return

        // 本机镜像总开关关着时不参与对账：本机本来就不显示对端通知，
        // 这里的「没有」不代表对端该补，照常回 need 会把整批通知重新灌进来。
        if (!ctx.mirrorEnabled) {
            log("镜像已关闭，跳过对账（本机不显示对端通知）")
            session?.sendText(Paths.SYNC_DATA, JsonFlat.encode(linkedMapOf("v" to 1, "need" to "")))
            return
        }

        val mineBefore = synchronized(mirrorShown) { mirrorShown.map { fp(it.key, it.value) }.toSet() }

        // 方向 1：本地窗口里有、对端账本里没有的，撤掉。
        // 例外一：本端账本为空时不做这次清理 —— 进程被杀后账本从零开始，这与「本来就没发过」
        // 无法区分，照常差集会把对端已经显示的通知整批撤掉（实测复现过）。宁可暂时留着。
        //
        // 例外二（阶段三 #16 / R7 / M4 验收④）：对端账本为空时同样不做这次清理。
        // R7 场景（通知访问权被系统回收、用户误关、ROM 重启进程）会让对端的 sentNotifs 归零，
        // 而本端 mirrorShown 还在——照常差集就会把本端正在显示的全部镜像判成「残留」撤掉，
        // 用户看到的是「另一台手机的通知突然被整批清空」。两端账本都保留时对账才有意义，
        // 任一端为空都意味着那一端无法自证，此时一律保留已显示的镜像。
        val remoteBlind = remote.isEmpty()
        val stale = if (mineBefore.isEmpty() || remoteBlind) {
            emptyList()
        } else {
            synchronized(mirrorShown) {
                mirrorShown.filter { (id, ts) -> fp(id, ts) !in remote }.keys.toList()
            }
        }
        stale.forEach { id ->
            NotifRenderer.cancelById(ctx, id)
            synchronized(mirrorShown) { mirrorShown.remove(id) }
        }

        // 方向 2：对端有、本机没有的，请求补发
        val need = remote - mineBefore
        session?.sendText(
            Paths.SYNC_DATA,
            JsonFlat.encode(linkedMapOf("v" to 1, "need" to need.joinToString(",")))
        )
        log(
            "对端发起对账：对端记录 ${remote.size} 条，本机显示 ${mineBefore.size} 条｜" +
                when {
                    mineBefore.isEmpty() -> "清理残留 0 条（本端账本为空，跳过清理）"
                    remoteBlind -> "清理残留 0 条（对端账本为空，按 R7 保留已显示镜像）"
                    else -> "清理残留 ${stale.size} 条"
                } +
                "，请求补发 ${need.size} 条"
        )
    }

    /** 收到对端的对账回应：按 need 从账本里取载荷补发（找不到说明已被上限挤掉）。 */
    private fun handleSyncData(body: String) {
        val m = runCatching { JsonFlat.decode(body) }.getOrNull()
        if (m == null) {
            log("对账回应解析失败：$body")
            return
        }
        val need = parseFpList((m["need"] as? String).orEmpty())
        if (need.isEmpty()) {
            log("对账完成：对端无缺失")
            return
        }
        if (state != LinkState.CONNECTED) return
        val s = session ?: return

        // 先在锁内挑出要补发的载荷，出锁再发帧：sendText 会进写队列，
        // 不该在持锁期间做（对账是低优先级的收尾动作，别拖慢收帧线程）。
        val toResend = synchronized(sentNotifs) {
            // 按账本顺序补发，保证对端上的先后与发生顺序一致
            sentNotifs.values.filter { fp(it.id, it.ts) in need }
        }
        toResend.forEach { p -> s.sendText(Paths.NOTIF_POST, p.toJson()) }
        val miss = need.size - toResend.size
        log(
            "对账补发：请求 ${need.size} 条，已补发 ${toResend.size} 条" +
                if (miss > 0) "，$miss 条超出本端记录范围（已放弃）" else ""
        )
    }

    /** 把本端方向配置推给对端（方案 §5.6.4 的 /notif/dir）。 */
    fun pushDirectionConfig(ctx: Context) {
        // K-03：只有本机改动才会走到这里，所以来源标记回落「本机」。
        // 对端同步进来的路径走 /notif/dir 分支，由那里写成「对端」。
        ctx.directionSource = DIRECTION_SOURCE_LOCAL
        val body = JsonFlat.encode(
            linkedMapOf(
                "enabled" to ctx.mirrorEnabled,
                "p2s" to ctx.primaryToSecondary,
                "s2p" to ctx.secondaryToPrimary,
                "role" to ctx.role.name,
                "ts" to System.currentTimeMillis(),
            )
        )
        session?.sendText(Paths.NOTIF_DIR, body)
        log("推送方向配置：$body")
        // #21：本机改了镜像总开关 / 角色 / 方向，让关心的模块重算一次（与是否连着无关）。
        ModuleRegistry.broadcastMirrorConfigChanged()
    }

    // ---------------------------------------------------------------- 音乐控制（§5.8）

    /**
     * 收到对端的媒体指令。
     *
     * 判据用 [peerMayControlMe] —— 和「本机要不要把状态推出去」是同一个函数，
     * 这样不会出现「对端看到状态、以为能控，结果命令被本机丢掉」。
     */
    private fun handleIncomingMediaCmd(cmd: MediaCmd) {
        val ctx = appCtx ?: return
        val allowed = peerMayControlMe(
            ctx.role, ctx.mediaEnabled,
            ctx.primaryControlsSecondary, ctx.secondaryControlsPrimary
        )
        if (!allowed) {
            log("音乐控制未授权（对端不在允许名单里），忽略 ${cmd.action}")
            return
        }
        // 音量单独走系统音频流：它不需要有活动播放会话（没在放歌也能先调好音量），
        // 也不能走 transportControls —— 那上面没有「设某个绝对值」的接口。
        // 绝对音量（SET_VOLUME，百分比）与相对音量（VOL_UP/VOL_DOWN，档数）分两条路：
        // 前者跨机型对齐百分比，后者等价于在对端按一下音量键。
        val isVolume = cmd.action.isVolume
        val ok = when (cmd.action) {
            MediaAction.SET_VOLUME -> MediaBridge.setVolumePercent(ctx, cmd.value)
            // 档数缺省/非法（≤0）按 1 档；方向由动作决定，不信报文里的正负号
            MediaAction.VOL_UP -> MediaBridge.adjustVolumeSteps(ctx, if (cmd.value <= 0) 1 else cmd.value)
            MediaAction.VOL_DOWN -> MediaBridge.adjustVolumeSteps(ctx, if (cmd.value <= 0) -1 else -cmd.value)
            else -> MediaBridge.exec(cmd.action)
        }
        log(
            when {
                ok && cmd.action == MediaAction.SET_VOLUME -> "← 执行远端指令 ${cmd.action}（${cmd.value}%）"
                ok && cmd.action.isStep -> "← 执行远端指令 ${cmd.action}（${kotlin.math.abs(cmd.value)} 档）"
                ok -> "← 执行远端指令 ${cmd.action}"
                cmd.action == MediaAction.SET_VOLUME ->
                    "← 远端音量指令 ${cmd.value}% 无效：本机音频服务不可用或音量被固定"
                isVolume -> "← 远端音量指令 ${cmd.action} 无效：本机音频服务不可用或音量被固定"
                else -> "← 远端指令 ${cmd.action} 无效：本机没有正在播放的会话"
            }
        )
        // 回推一次结果：有些播放器改状态后不会立刻回调 onPlaybackStateChanged，
        // 不回推的话对端按钮会一直停在旧图标上。
        mediaHandler.postDelayed({
            onLocalMediaChanged(MediaBridge.snapshot(ctx))
        }, 500)
    }

    /** 本机媒体状态变了：更新 UI 缓存，必要时推给对端。 */
    private fun onLocalMediaChanged(s: MediaState) {
        localMedia = s
        val ctx = appCtx ?: return
        val allowed = peerMayControlMe(
            ctx.role, ctx.mediaEnabled,
            ctx.primaryControlsSecondary, ctx.secondaryControlsPrimary
        )
        if (!allowed) return
        if (state != LinkState.CONNECTED) return
        session?.sendText(Paths.MEDIA_STATE, s.toJson())
    }

    /**
     * 强制重推一次本机媒体状态。
     *
     * 用在「刚打开开关 / 刚改完方向 / 刚收到对端的方向配置」这几个时刻 ——
     * 这些时刻状态本身没变，[MediaBridge] 的去重会把推送吞掉，
     * 但对端恰恰是在这些时刻最需要知道「你现在在放什么」。
     */
    fun refreshMediaState() {
        val ctx = appCtx ?: return
        MediaBridge.invalidate()
        onLocalMediaChanged(MediaBridge.snapshot(ctx))
    }

    /**
     * 此刻是否允许本机控制对端音乐：已连接 + 本机开关 + 控制方向 + 对端总开关。
     *
     * 和 UI 按钮的 enabled 判据、[MediaMirror] 的挂载判据必须完全一致，
     * 否则会出现「按钮已禁用，但卡片还显示对端正在播放 / 本机媒体通知还挂着」。
     */
    private fun canControlPeerMediaNow(): Boolean {
        val ctx = appCtx ?: return false
        if (state != LinkState.CONNECTED) return false
        return canControlPeerMedia(
            ctx.role, ctx.mediaEnabled,
            ctx.primaryControlsSecondary, ctx.secondaryControlsPrimary,
            peerMediaEnabled
        )
    }

    /**
     * 权限被收回时清掉缓存的对端播放状态与本地媒体镜像；仍允许时不做任何事。
     *
     * 调用时机：开关/方向变化、对端 `/media/dir` 改了开关或方向、握手落定对端开关、
     * 角色变化（让位/用户切换）——这些时刻已有的 [peerMedia] 可能瞬间变成过期数据，
     * 而 [MediaMirror] 一旦挂上就会让本机系统媒体会话锁在「对端正在播放」。
     */
    private fun reconcileMediaAccess() {
        val ctx = appCtx ?: return
        if (canControlPeerMediaNow()) return
        val hadStale = peerMedia.hasSession || peerMedia.playing || peerMedia.vol >= 0
        peerMedia = MediaState()
        MediaMirror.clear(ctx)
        if (hadStale) log("本机未获准控制对端音乐，已清除对端播放状态与本地媒体镜像")
    }

    /**
     * 音乐控制权限/配置变化后的统一对账入口（角色、本机开关、方向、对端开关）。
     *
     * 先按最新权限撤掉不该留的对端状态/镜像；再照旧补推一次本机状态（这些时刻状态本身没变，
     * [MediaBridge] 去重会吞掉推送，而对端此刻最需要知道本机在放什么）。[onLocalMediaChanged]
     * 内部自带 peerMayControlMe 闸门，不会越权外推。
     */
    fun refreshMediaAccess() {
        reconcileMediaAccess()
        refreshMediaState()
    }

    /**
     * 本机去控制对端的播放（UI 上的 ⏮ ⏯ ⏭），或调对端音量
     * （[MediaAction.SET_VOLUME] + 百分比，[MediaAction.VOL_UP] / [MediaAction.VOL_DOWN] + 档数）。
     *
     * @param value SET_VOLUME 用：目标音量百分比 0..100；
     *              VOL_UP / VOL_DOWN 用：档数，缺省或 ≤0 一律按 1 档
     * @return false 表示没发出去（未连接 / 未开启 / 方向不允许），UI 应给出提示而不是静默失败
     */
    fun sendMediaCmd(ctx: Context, action: MediaAction, value: Int = -1): Boolean {
        if (state != LinkState.CONNECTED) {
            log("未连接，音乐控制不可用")
            return false
        }
        val allowed = mayControlPeer(
            ctx.role, ctx.mediaEnabled,
            ctx.primaryControlsSecondary, ctx.secondaryControlsPrimary
        )
        if (!allowed) {
            log("音乐控制未开启或方向不允许（本机不能控制对端）")
            return false
        }
        // 被控端总开关关了就会在 peerMayControlMe 处静默拒收；本机侧提前拦下并说清原因，
        // 不再“发出去了但对面什么也没发生”。
        if (!peerMediaEnabled) {
            log("对端音乐控制未开启（或握手尚未完成），已拦截 $action")
            return false
        }
        // 相对音量的 value 是「档数」而非百分比：默认 -1 属于「不传」，这里归一为 1 档，
        // 免得对端还要替我们猜一次缺省值
        val arg = if (action.isStep) (if (value <= 0) 1 else value) else value
        val sent = session?.sendText(
            Paths.MEDIA_CMD,
            MediaCmd(action, System.currentTimeMillis(), arg).toJson()
        ) == true
        if (!sent) {
            // P0：CONNECTED 在 socket 连上就置位，V3 密钥要等 /hello 往返；窗口内 send() 会丢帧，
            // 旧实现照样记「→ 发出…」并返回 true，用户以为发出去了其实没有。
            log("✗ 媒体指令 $action 未发出：会话密钥协商中或连接刚断开，请稍后重试")
            return false
        }
        when {
            action == MediaAction.SET_VOLUME -> log("→ 发出音量指令：对端 $arg%")
            action.isStep -> log("→ 发出音量指令：对端 ${action.name} $arg 档")
            else -> log("→ 发出媒体指令 $action")
        }
        return true
    }

    /** 把本端音乐控制方向配置推给对端（和 /notif/dir 同构）。 */
    fun pushMediaDirectionConfig(ctx: Context) {
        // K-04：同 pushDirectionConfig，本机改动才走到这里。
        ctx.mediaDirectionSource = DIRECTION_SOURCE_LOCAL
        val body = JsonFlat.encode(
            linkedMapOf(
                "enabled" to ctx.mediaEnabled,
                "p2s" to ctx.primaryControlsSecondary,
                "s2p" to ctx.secondaryControlsPrimary,
                "role" to ctx.role.name,
                "ts" to System.currentTimeMillis(),
            )
        )
        session?.sendText(Paths.MEDIA_DIR, body)
        log("推送音乐控制配置：$body")
        // 配置一变（总开关 / 方向）：允许控制则补推本机状态，不允许则撤掉对端状态与本机镜像
        refreshMediaAccess()
    }

    /**
     * 让对端把它某个「可被唤醒的音乐软件」拉到前台（本机卡片上对端列表里的按钮）。
     *
     * 授权闸与 [sendMediaCmd] 完全一致（已连接 + 本机开关 + 方向 + 对端总开关），
     * 对端收到 `/media/launch` 后还会用 [peerMayControlMe] 再验一次，且只允许启动它**自己列表里**的包。
     *
     * @param pkg 要唤醒的对端应用包名（来自 [peerWakeApps]，即对端同步来的列表）
     * @return false 表示没发出去，原因已写进 [wakeStatus] 供卡片显示
     */
    fun sendMediaWake(ctx: Context, pkg: String): Boolean {
        if (state != LinkState.CONNECTED) {
            setWakeStatus("未连接，无法唤醒对端", -1)
            log("未连接，唤醒对端音乐软件不可用")
            return false
        }
        val allowed = mayControlPeer(
            ctx.role, ctx.mediaEnabled,
            ctx.primaryControlsSecondary, ctx.secondaryControlsPrimary
        )
        if (!allowed) {
            setWakeStatus("音乐控制未开启或方向不允许（本机不能控制对端）", -1)
            log("音乐控制未开启或方向不允许（本机不能控制对端），已拦截唤醒")
            return false
        }
        if (!peerMediaEnabled) {
            setWakeStatus("对端未开启音乐控制（或握手尚未完成）", -1)
            log("对端音乐控制未开启（或握手尚未完成），已拦截唤醒")
            return false
        }
        val p = pkg.trim()
        if (!isValidWakePkg(p)) {
            setWakeStatus("要唤醒的应用包名非法", -1)
            log("✗ 唤醒请求包名非法，已拦截：$p")
            return false
        }
        val fallbackApp = peerWakeApps.firstOrNull { it.pkg == p }?.app.orEmpty()
        val label = MediaWake.resolveLabel(ctx, p, fallbackApp).ifEmpty { p }
        val id = UUID.randomUUID().toString().replace("-", "").take(16)
        val sent = session?.sendText(
            Paths.MEDIA_LAUNCH,
            MediaLaunchReq(id = id, pkg = p, ts = System.currentTimeMillis()).toJson()
        ) == true
        if (!sent) {
            // 与 sendMediaCmd 同一个坑：CONNECTED 在 socket 连上就置位，密钥未就绪时 send() 会丢帧
            setWakeStatus("唤醒请求未发出：会话密钥协商中或连接刚断开，请稍后重试", -1)
            log("✗ 唤醒请求未发出：会话密钥协商中或连接刚断开")
            return false
        }
        wakePendingId = id
        wakePendingLabel = label
        setWakeStatus("正在唤醒对端「$label」…", 0)
        log("→ 请求唤醒对端「$label」（$p）")
        mediaHandler.postDelayed({
            if (wakePendingId == id) {
                wakePendingId = ""
                wakePendingLabel = ""
                setWakeStatus("对端未响应（可能对端版本较旧或连接刚断开）", -1)
                log("✗ 唤醒请求超时未收到回执：$label")
            }
        }, WAKE_ACK_TIMEOUT_MS)
        return true
    }

    /**
     * 把本机「可被对端唤醒的音乐软件」列表推给对端（握手完成 / 本机修改列表后调用）。
     *
     * 空列表也照发：得让对端把本机已移除的应用按钮清掉（对端收到空列表即清空显示）。
     * 推送时重置本次唤醒结果（列表变了，旧结论不再适用）。
     */
    fun pushMediaWakeConfig(ctx: Context) {
        val apps = sanitizeWakeApps(ctx.mediaWakeApps)
        wakePendingId = ""
        wakePendingLabel = ""
        setWakeStatus("", 0)
        val body = MediaWakeList(apps = apps, ts = System.currentTimeMillis()).toJson()
        val ok = session?.sendText(Paths.MEDIA_WAKE, body) == true
        log(
            when {
                ok && apps.isEmpty() -> "→ 同步可被唤醒列表：（空）"
                ok -> "→ 同步可被唤醒列表：${wakeListLabel(apps)}"
                else -> "✗ 可被唤醒列表未同步：当前未连接（下次握手后自动补发）"
            }
        )
    }

    // ---------------------------------------------------------------- 监听器自愈

    /**
     * 修复「假在线」的监听器。
     *
     * 实测 HyperOS 上会出现：授权位有、ServiceRecord 有，但 live listener 列表里没有，
     * onNotificationPosted 永不触发。requestRebind() 是官方提供的重绑手段（API 24+）。
     *
     * v1.1-beta7：改为走 NotifListenerService.requestRebind(ctx, ...)，不再依赖监听器实例
     * 是否存在（备用机上实例恒为 null，旧实现那样先判实例就直接失败），内部有 30s 节流。
     */
    fun repairListener(ctx: Context) {
        val ok = NotifListenerService.requestRebind(ctx, "manual")
        log(if (ok) "已请求重绑通知监听器" else "重绑请求被节流或失败（30s 内只能触发一次）")
    }

    fun roleOf(ctx: Context): Role = ctx.role
}
