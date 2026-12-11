package com.duallink.app.link

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import com.duallink.app.media.MediaBridge
import com.duallink.app.model.Role
import com.duallink.app.model.mayControlPeer
import com.duallink.app.model.mediaSwitchesToPreset
import com.duallink.app.model.peerMayControlMe
import com.duallink.app.model.shouldSendNotification
import com.duallink.app.model.switchesToPreset
import com.duallink.app.notif.NotifListenerService
import com.duallink.app.notif.NotifRenderer
import com.duallink.app.prefs.Prefs
import com.duallink.app.prefs.Prefs.DIRECTION_SOURCE_LOCAL
import com.duallink.app.prefs.Prefs.DIRECTION_SOURCE_PEER
import com.duallink.app.prefs.Prefs.mediaDirectionSource
import com.duallink.app.prefs.Prefs.mediaEnabled
import com.duallink.app.prefs.Prefs.mediaPreset
import com.duallink.app.prefs.Prefs.mirrorEnabled
import com.duallink.app.prefs.Prefs.notifWhitelist
import com.duallink.app.prefs.Prefs.notifWhitelistEnabled
import com.duallink.app.prefs.Prefs.mirrorPreset
import com.duallink.app.prefs.Prefs.directionSource
import com.duallink.app.prefs.Prefs.lastPeerId
import com.duallink.app.prefs.Prefs.trustedPeerIds
import com.duallink.app.prefs.Prefs.resetPeerBinding
import com.duallink.app.prefs.Prefs.primaryControlsSecondary
import com.duallink.app.prefs.Prefs.primaryToSecondary
import com.duallink.app.prefs.Prefs.role
import com.duallink.app.prefs.Prefs.secondaryControlsPrimary
import com.duallink.app.prefs.Prefs.secondaryToPrimary
import com.duallink.proto.Frame
import com.duallink.proto.JsonFlat
import com.duallink.proto.MediaAction
import com.duallink.proto.MediaCmd
import com.duallink.proto.MediaState
import com.duallink.proto.NotifPayload
import com.duallink.proto.Paths
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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

    @Volatile
    private var appCtx: Context? = null

    @Volatile
    var session: LinkSession? = null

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

    /** 本机稳定 ID（方案 §5.6.5：SHA-256(ANDROID_ID)[0..16]），用于传输角色协商。 */
    var deviceId: String = ""
        private set

    private val ring = ArrayDeque<String>()
    private val dedup = LinkedHashSet<String>()

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
        NotifRenderer.ensureChannel(ctx.applicationContext)
        if (deviceId.isEmpty()) deviceId = hashDeviceId(ctx.applicationContext)
        // 媒体状态变了就往对端推（§5.8）。MediaBridge 只负责「读到状态」，推不推由这里判断。
        MediaBridge.onStateChanged = { s -> onLocalMediaChanged(s) }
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
        // v1.1-beta8（阶段一第 3 项）：链路刚连上的瞬间是后台 bind 最容易放行的窗口
        // ——进程正被对端读写、系统刚处理完蓝牙回调，ColorOS 的 AppStartupManager
        // 对这种「活跃进程」通常不拦。借这个时机补一次监听器自愈，成本为零。
        if (s == LinkState.CONNECTED && prev != LinkState.CONNECTED) {
            com.duallink.app.notif.NotifGuard.kick("link_connected")
        }
    }

    fun log(msg: String) {
        val line = "[${SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date())}] $msg"
        Log.i(TAG, msg)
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

    /** 日志 / 状态栏只露短标识，不写完整 deviceId（K-12）。 */
    private fun shortId(id: String): String = if (id.length <= 8) id else id.take(8)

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
        val s = session ?: return
        if (s.isServer) s.dropPeer("已解除对端绑定") else s.close()
    }

    /**
     * 准入判定 + 信任列表维护（K-01）。
     *
     * 规则：在集合内 → 直通；集合为空 → 按 TOFU 接纳，但历史 lastPeerId 存在且
     * 不是这台时拒绝，避免老用户升级后被陌生设备顶掉；集合非空且不含该 id → 拒绝。
     */
    private fun admitPeer(ctx: Context, pid: String): Boolean {
        val trusted = ctx.trustedPeerIds
        if (pid in trusted) return true
        val last = ctx.lastPeerId
        if (trusted.isNotEmpty() || (last.isNotEmpty() && last != pid)) return false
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

    /** 组 /hello：交换 deviceId、角色、方向配置、能力集。 */
    fun buildHello(ctx: Context): String = JsonFlat.encode(
        linkedMapOf(
            "v" to 1,
            "deviceId" to deviceId,
            "role" to ctx.role.name,
            "enabled" to ctx.mirrorEnabled,
            "p2s" to ctx.primaryToSecondary,
            "s2p" to ctx.secondaryToPrimary,
            // 音乐控制方向（§5.8）——和上面通知那组是**独立的**，不能混用
            "mEnabled" to ctx.mediaEnabled,
            "mP2s" to ctx.primaryControlsSecondary,
            "mS2p" to ctx.secondaryControlsPrimary,
            "caps" to "notif,media",
            "ts" to System.currentTimeMillis(),
        )
    )

    fun onPeerHello(map: Map<String, Any?>) {
        // K-02：deviceId 是传输角色协商的输入（§5.5 字典序），空串或超长会操纵角色让位，
        // 必须在进入任何状态更新之前挡掉。
        val pid = (map["deviceId"] as? String).orEmpty().trim()
        if (pid.isEmpty() || pid.length > MAX_DEVICE_ID_LEN) {
            rejectPeer("对端 deviceId 非法（${pid.length} 字符），已断开")
            return
        }
        // K-01：RFCOMM 的 secure socket 只保证链路层加密，不保证对端就是上次那台设备，
        // 这里补一层应用层准入。
        val ctxChk = appCtx
        if (ctxChk != null && !admitPeer(ctxChk, pid)) {
            rejectPeer("未信任设备 ${shortId(pid)} 尝试连接，已拒绝")
            return
        }

        peerDeviceId = pid
        // K-05：准入已通过，立刻建立本会话的 HMAC 密钥。必须早于后面任何一次 send
        // （角色让位 pushDirectionConfig、媒体状态补推都会发帧），否则这些帧会因
        // 密钥未就绪被传输层丢弃。
        session?.establishCrypto(pid)
        peerRole = (map["role"] as? String).orEmpty()
        peerEnabled = map["enabled"] as? Boolean ?: true
        peerP2s = map["p2s"] as? Boolean ?: true
        peerS2p = map["s2p"] as? Boolean ?: false
        peerMediaEnabled = map["mEnabled"] as? Boolean ?: false
        peerMediaP2s = map["mP2s"] as? Boolean ?: false
        peerMediaS2p = map["mS2p"] as? Boolean ?: true

        // 持久化对端 ID：下次开机自动重连时要用它算传输角色（方案 §5.5 字典序）
        val ctx0 = appCtx
        if (ctx0 != null && peerDeviceId.isNotEmpty()) {
            ctx0.lastPeerId = peerDeviceId
        }

        log("🤝 握手完成｜对端 ${peerDeviceId.ifEmpty { "?" }}｜角色 $peerRole｜方向 p2s=$peerP2s s2p=$peerS2p")

        val ctx = appCtx ?: return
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
            } else {
                log("⚠️ 两端角色相同（都是${ctx.role.label}）—— 等对端让位后再同步方向")
            }
        }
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
    }

    // ---------------------------------------------------------------- 收帧

    fun onFrame(frame: Frame) {
        when (frame.path) {
            Paths.NOTIF_POST -> {
                val payload = runCatching { NotifPayload.fromJson(frame.bodyText()) }.getOrElse {
                    log("通知帧解析失败：${it.message}")
                    return
                }
                handleIncomingNotification(payload)
            }

            Paths.NOTIF_REMOVE -> {
                val payload = runCatching { NotifPayload.fromJson(frame.bodyText()) }.getOrElse {
                    log("消除帧解析失败：${it.message}")
                    return
                }
                val ctx = appCtx
                if (ctx != null) {
                    // 消除是幂等操作，故意不进去重表：同一帧重传时 cancel 两次无害，
                    // 进了去重表反而会在「post 后紧跟 remove」的快节奏下误伤
                    NotifRenderer.cancel(ctx, payload)
                    log("← 对端已划掉 ${payload.app}：${payload.title}")
                }
            }

            Paths.NOTIF_DIR -> {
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
            }

            Paths.MEDIA_CMD -> {
                val cmd = runCatching { MediaCmd.fromJson(frame.bodyText()) }.getOrElse {
                    log("媒体指令解析失败：${it.message}")
                    return
                }
                handleIncomingMediaCmd(cmd)
            }

            Paths.MEDIA_STATE -> {
                val s = runCatching { MediaState.fromJson(frame.bodyText()) }.getOrElse {
                    log("媒体状态解析失败：${it.message}")
                    return
                }
                peerMedia = s
                log(
                    "← 对端播放：${if (s.playing) "▶" else "⏸"} " +
                        if (s.hasSession) "${s.title.ifEmpty { s.app }} — ${s.artist}" else "（无播放会话）"
                )
            }

            Paths.MEDIA_DIR -> {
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
                // 方向可能刚变，立刻补推一次本机状态
                refreshMediaState()
            }

            else -> log("未处理的路径：${frame.path}（${frame.body.size}B）")
        }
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
        log("← 收到通知 ${p.app}：${p.title}｜${p.text.take(20)}")
    }

    // ---------------------------------------------------------------- 发帧

    /** NotificationListenerService 抓到通知后调这里。 */
    fun onLocalNotification(p: NotifPayload) {
        lastNotifAt = System.currentTimeMillis()
        val ctx = appCtx ?: return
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
            return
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
                return
            }
        }

        if (state != LinkState.CONNECTED) {
            Log.d(TAG, "未连接，跳过：${p.app}")
            return
        }

        val s = session
        if (s == null) {
            // v1.1-beta6 修正：这里原本是 session?.sendText(...) 后无条件打「发出通知」，
            // 连接状态已 CONNECTED 但 session 还没挂上时会打出「发出去了」的假日志 ——
            // 排查时会被误导成「对端没渲染」。现在会话为空直接记录真实原因。
            log("会话为空，通知未发出：${p.app} pkg=${p.pkg}")
            return
        }
        s.sendText(Paths.NOTIF_POST, p.toJson())
        log("→ 发出通知 ${p.app}：${p.title}｜${p.text.take(20)}")
    }

    /**
     * 本机通知被划掉后由 [com.duallink.app.notif.NotifListenerService] 调这里，
     * 把消除同步给对端（方案 §5.2 的 /notif/remove）。
     *
     * 判据和 [onLocalNotification] 完全一致：同方向才发、未连接跳过。
     * 已知限制：断连期间的消除会丢（对端镜像残留），等 /sync/req 补发一起解决 ——
     * 补发要靠「对端还留着哪些通知」的状态对账，单独发历史 remove 帧解决不了。
     */
    fun onLocalNotificationRemoved(p: NotifPayload) {
        lastNotifAt = System.currentTimeMillis()
        val ctx = appCtx ?: return
        if (!shouldSendNotification(ctx.role, ctx.mirrorEnabled, ctx.primaryToSecondary, ctx.secondaryToPrimary)) {
            Log.d(TAG, "方向不允许，跳过消除：${p.app}")
            return
        }
        if (state != LinkState.CONNECTED) {
            Log.d(TAG, "未连接，跳过消除：${p.app}")
            return
        }
        session?.sendText(Paths.NOTIF_REMOVE, p.toJson())
        log("→ 同步消除 ${p.app}：${p.title}")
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
        val isVolume = cmd.action == MediaAction.SET_VOLUME
        val ok = if (isVolume) {
            MediaBridge.setVolumePercent(ctx, cmd.value)
        } else {
            MediaBridge.exec(cmd.action)
        }
        log(
            when {
                ok && isVolume -> "← 执行远端指令 ${cmd.action}（${cmd.value}%）"
                ok -> "← 执行远端指令 ${cmd.action}"
                isVolume -> "← 远端音量指令 ${cmd.value}% 无效：本机音频服务不可用或音量被固定"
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
     * 本机去控制对端的播放（UI 上的 ⏮ ⏯ ⏭），或调对端音量（[MediaAction.SET_VOLUME] + [value]）。
     *
     * @param value 只有 SET_VOLUME 用：目标音量百分比 0..100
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
        session?.sendText(
            Paths.MEDIA_CMD,
            MediaCmd(action, System.currentTimeMillis(), value).toJson()
        )
        if (action == MediaAction.SET_VOLUME) log("→ 发出音量指令：对端 $value%")
        else log("→ 发出媒体指令 $action")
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
        // 配置一变，本机是否该往外推状态也跟着变，立刻补一次
        refreshMediaState()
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
