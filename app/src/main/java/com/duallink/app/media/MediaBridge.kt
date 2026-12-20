package com.duallink.app.media

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.provider.Settings
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.duallink.app.notif.NotifListenerService
import com.duallink.app.prefs.Prefs.mediaEnabled
import com.duallink.proto.MediaAction
import com.duallink.proto.MediaState
import java.util.concurrent.ConcurrentHashMap

/**
 * 本机媒体会话的读写桥（方案 §5.8）。
 *
 * ## 权限从哪来（这是整个功能能成立的关键）
 *
 * `MediaSessionManager.getActiveSessions()` 正常需要 `MEDIA_CONTENT_CONTROL`
 * ——那是系统签名权限，第三方 App 拿不到。
 *
 * 但还有一个公开的旁路：**已启用的 NotificationListenerService 可以凭自己的
 * ComponentName 调用它**。我们本来就要通知使用权（做通知镜像），所以这条路是白送的：
 *
 * ```kotlin
 * msm.getActiveSessions(ComponentName(ctx, NotifListenerService::class.java))
 * ```
 *
 * 所以**不需要申请任何新权限**，也不需要 `FOREGROUND_SERVICE_MEDIA_PLAYBACK`
 * （我们只下命令，不自己播）。
 *
 * ## 为什么要挑一个「活动会话」
 *
 * 一台手机上同时可能有 QQ 音乐、B 站、播客、系统媒体控件好几个会话。
 * 手表那类遥控器的做法是控制「当前那个」——用户按下暂停时想暂停的显然是他正在听的那个。
 */
object MediaBridge {

    private const val TAG = "DualLink-Media"

    /** 下发后等多久再开始复核是否真的生效（毫秒）。太短播放器还没反应过来，太长对端体感延迟明显。 */
    private const val VERIFY_DELAY_MS = 250L

    /** 复核轮询间隔（毫秒）。 */
    private const val VERIFY_STEP_MS = 200L

    /** 复核最长等待（毫秒）：有的 ROM 上 STREAM_MUSIC 要淡出/缓冲后才转为不活跃，一次性判定会误报。 */
    private const val VERIFY_TIMEOUT_MS = 1500L

    /** 最多在多少个候选会话上重试同一条指令。 */
    private const val MAX_CANDIDATES = 3

    /**
     * 单次相对音量最多走几档。
     *
     * 协议里档数是可带的参数，但一次报文跳十档没有任何体感意义（系统音量键长按也只是连续发单档），
     * 更大的值更可能是两端版本口径不一致或报文被改，夹住比照做安全。
     */
    private const val MAX_VOLUME_STEPS = 5

    /** 音量下发后读回校验的等待次数 / 间隔：刚下发的值可能异步落盘，读太早会误判成未生效。 */
    private const val VOLUME_SETTLE_TRIES = 2
    private const val VOLUME_SETTLE_STEP_MS = 30L

    /** 相对步进逼近目标时的最大步数（ColorOS 实测 0..160、每步 10，最多 16 步；留足余量防死循环）。 */
    private const val MAX_VOLUME_DRIVE_STEPS = 200

    /** 状态变化回调（元数据或播放态变了才触发，位置变化不触发）。 */
    @Volatile
    var onStateChanged: ((MediaState) -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())

    private var appCtx: Context? = null
    private var msm: MediaSessionManager? = null
    private var controller: MediaController? = null

    /**
     * 候选会话，按「该被控制」的分数降序。
     *
     * 只留一个 [controller] 是不够的：国产 ROM 上一台机器常有多个会话，
     * 排第一的那个可能压根不响应 transportControls（比如只做通知展示的壳会话），
     * 这时必须能顺位换下一个重发，而不是「命令发出去了、什么也没发生」。
     */
    private var candidates: List<MediaController> = emptyList()

    private var sessionListener: MediaSessionManager.OnActiveSessionsChangedListener? = null

    /** 音量监听（音量不是播放器通知我们的，得自己盯系统设置）。 */
    private var volumeObserver: ContentObserver? = null

    /** 上一次广播出去的状态签名，用来压掉重复推送。 */
    private var lastSignature: String? = null

    /** 应用名缓存：`pkg -> label`。snapshot() 在每条音量/播放回调里都会被调用，不能每次查 PackageManager。 */
    private val appLabelCache = ConcurrentHashMap<String, String>()

    /** 应用名缓存上限：正常只会缓存正在播放过的应用（个位数），防异常场景无限增长。 */
    private const val APP_LABEL_CACHE_MAX = 64

    private val controllerCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = emit()
        override fun onMetadataChanged(metadata: MediaMetadata?) = emit()
        override fun onSessionDestroyed() {
            Log.i(TAG, "会话被销毁，重新挑选活动会话")
            refresh()
        }
    }

    // ---------------------------------------------------------------- 生命周期

    /**
     * 开始监听媒体会话变化。
     *
     * 幂等，可以反复调用（服务重启、监听器重绑之后都需要重来一次）。
     * 没有通知使用权时会抛 SecurityException —— 这里吞掉并返回 false，
     * 由调用方决定要不要提示用户。
     */
    fun attach(ctx: Context): Boolean {
        appCtx = ctx.applicationContext
        // 音量监听与媒体会话**互相独立**：即使当前没有播放会话、甚至拿不到通知使用权，
        // 也要能上报本机音量、并在对端只是拨音量时把状态推过去。
        watchVolume(ctx.applicationContext)
        if (msm != null && sessionListener != null) {
            refresh()
            return true
        }
        val manager = ctx.getSystemService(MediaSessionManager::class.java) ?: run {
            Log.w(TAG, "本机没有 MediaSessionManager")
            return false
        }
        return try {
            val l = MediaSessionManager.OnActiveSessionsChangedListener { list ->
                bindBest(list)
            }
            manager.addOnActiveSessionsChangedListener(l, listenerComponent(ctx))
            msm = manager
            sessionListener = l
            refresh()
            Log.i(TAG, "媒体会话监听已挂上")
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "没有通知使用权，无法读取媒体会话：${e.message}")
            false
        } catch (t: Throwable) {
            Log.w(TAG, "挂载媒体监听失败：${t.javaClass.simpleName}: ${t.message}")
            false
        }
    }

    fun detach() {
        val m = msm
        val l = sessionListener
        if (m != null && l != null) {
            runCatching { m.removeOnActiveSessionsChangedListener(l) }
        }
        sessionListener = null
        unwatchVolume()
        unbindController()
        candidates = emptyList()
        msm = null
        lastSignature = null
    }

    /**
     * 盯系统音量变化。
     *
     * 为什么不用 AudioManager 的监听：它没有「音量变了」的回调（只有焦点变化），
     * 唯一干净的公开入口是 `Settings.System` 的 `volume_*` 项，变化会走 ContentObserver。
     * 注册整张 System 表 + `notifyForDescendants`，回调里只认路径里带 `volume` 的，
     * 这样不管是扬声器还是蓝牙绝对音量（`volume_music_headset` / `a2dp`）都能收到。
     */
    private fun watchVolume(ctx: Context) {
        if (volumeObserver != null) return
        val obs = object : ContentObserver(main) {
            override fun onChange(selfChange: Boolean) {
                if (appCtx?.mediaEnabled == true) emit()
            }

            override fun onChange(selfChange: Boolean, uri: Uri?) {
                // 音乐控制总开关关闭时本机不会把媒体状态推给对端：整张 Settings.System 的监听
                // （亮度等系统设置变化也可能回调到根 uri）直接短路，不读 PackageManager、不算签名。
                // 之后打开开关时 LinkHub.pushMediaDirectionConfig → refreshMediaState() 会补推。
                val ctx = appCtx ?: return
                if (!ctx.mediaEnabled) return
                // 部分 ROM（MIUI / HyperOS）只通知到 system 根 uri、不带具体 key，
                // 所以「uri 为空 / 是根 / 路径里带 volume」都算数；
                // 真的重复推送交给 emit() 的签名去重挡掉。
                val s = uri?.toString()
                if (s == null || s.contains("volume") || s == Settings.System.CONTENT_URI.toString()) emit()
            }
        }
        runCatching {
            ctx.contentResolver.registerContentObserver(
                Settings.System.CONTENT_URI, true, obs,
            )
        }.onSuccess {
            volumeObserver = obs
            Log.i(TAG, "音量监听已挂上")
        }.onFailure {
            Log.w(TAG, "挂载音量监听失败：${it.message}")
        }
    }

    private fun unwatchVolume() {
        val o = volumeObserver ?: return
        runCatching { appCtx?.contentResolver?.unregisterContentObserver(o) }
        volumeObserver = null
    }

    private fun listenerComponent(ctx: Context) =
        ComponentName(ctx, NotifListenerService::class.java)

    // ---------------------------------------------------------------- 选会话

    /** 重新拉一次会话列表并绑定「最该被控制」的那个。 */
    fun refresh() {
        val ctx = appCtx ?: return
        val manager = msm ?: return
        val list = try {
            manager.getActiveSessions(listenerComponent(ctx))
        } catch (e: SecurityException) {
            Log.w(TAG, "读取会话被拒：${e.message}")
            return
        } catch (t: Throwable) {
            Log.w(TAG, "读取会话失败：${t.message}")
            return
        }
        bindBest(list)
    }

    private fun bindBest(list: List<MediaController>?) {
        val ranked = rank(list.orEmpty())
        candidates = ranked
        val best = ranked.firstOrNull()
        if (best?.sessionToken == controller?.sessionToken) {
            emit()
            return
        }
        unbindController()
        controller = best
        if (best != null) {
            runCatching { best.registerCallback(controllerCallback, main) }
            Log.i(
                TAG,
                "接管会话：${best.packageName ?: "?"}，候选 ${ranked.size} 个"
                    + "（${ranked.joinToString { it.packageName ?: "?" }}）",
            )
        } else {
            Log.i(TAG, "当前没有可控制的播放会话")
        }
        emit()
    }

    private fun unbindController() {
        controller?.let { c -> runCatching { c.unregisterCallback(controllerCallback) } }
        controller = null
    }

    /**
     * 把会话列表按「最该被控制」的分数降序排好。
     *
     * 打分而不是「取第一个」：列表顺序由系统给，不保证正在播的那个排前面。
     * 正在播 > 缓冲/切歌中 > 暂停 > 其他；同分时带标题的优先，再同分取最近更新的。
     *
     * **一个会话都不丢**：国产 ROM / 部分播放器经常不上报 `playbackState`
     * （`playbackState == null`），旧实现 `filter { it.playbackState != null }` 会把这类
     * 会话整条滤掉，再加 `takeIf { score > 0 }` 兜一层，结果就是「对端能调音量，
     * 一按暂停却说没有活动会话」。现在这类会话给 1 分（排在所有有明确状态的会话之后），
     * 但始终留在候选列表里，下发时依然能兜底。
     */
    private fun rank(list: List<MediaController>): List<MediaController> {
        // 自身会话必须排除（v1.1-beta9 上岛）：MediaMirror 用本应用包名建了一个
        // DualLinkMirror 会话，getActiveSessions() 会把它当成「本机播放器」列进来，
        // snapshot() 于是把对端那首歌当成自己的状态回推给对端，两端互相镜像成环，
        // 实测表现是 PLAY/PAUSE 每秒抖动、岛上的歌名来回跳。按包名整条滤掉最稳。
        val selfPkg = appCtx?.packageName
        val scoped = if (selfPkg.isNullOrEmpty()) list else list.filter { it.packageName != selfPkg }

        fun score(c: MediaController): Int {
            val state = c.playbackState?.state ?: return 1
            val base = when (state) {
                PlaybackState.STATE_PLAYING -> 100
                PlaybackState.STATE_BUFFERING,
                PlaybackState.STATE_CONNECTING,
                PlaybackState.STATE_SKIPPING_TO_NEXT,
                PlaybackState.STATE_SKIPPING_TO_PREVIOUS,
                PlaybackState.STATE_SKIPPING_TO_QUEUE_ITEM -> 80
                PlaybackState.STATE_PAUSED -> 50
                else -> 0
            }
            val hasTitle = if (!c.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).isNullOrEmpty()) 10 else 0
            return base + hasTitle
        }

        val cmp = compareBy<MediaController> { score(it) }
            .thenBy { it.playbackState?.lastPositionUpdateTime ?: 0L }
        return scoped.sortedWith(cmp.reversed())
    }

    // ---------------------------------------------------------------- 读状态

    /** 当前状态快照。没有可控制会话时返回 [MediaState] 空对象（`hasSession == false`）。 */
    fun snapshot(ctx: Context): MediaState {
        val c = controller
            ?: return MediaState(ts = System.currentTimeMillis(), vol = currentVolumePercent(ctx))
        val md = c.metadata
        val ps = c.playbackState
        val pkg = c.packageName ?: ""
        return MediaState(
            pkg = pkg,
            app = appLabel(ctx, pkg),
            title = md?.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty(),
            artist = md?.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty(),
            album = md?.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty(),
            playing = ps?.state == PlaybackState.STATE_PLAYING,
            pos = ps?.position ?: 0L,
            dur = md?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L,
            ts = System.currentTimeMillis(),
            // 有播放会话时也必须带音量：音量与「有没有在播」无关，
            // 漏了这里会让正在播歌时对端滑块退化成「尚未上报」。
            vol = currentVolumePercent(ctx),
        )
    }

    private fun appLabel(ctx: Context, pkg: String): String {
        if (pkg.isEmpty()) return ""
        appLabelCache[pkg]?.let { return it }
        val label = try {
            val pm = ctx.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        } catch (t: Throwable) {
            pkg
        }
        if (appLabelCache.size >= APP_LABEL_CACHE_MAX) appLabelCache.clear()
        appLabelCache[pkg] = label
        return label
    }

    // ---------------------------------------------------------------- 下命令

    /**
     * 执行一条媒体指令。
     *
     * @return false 表示当前没有可下发的会话（对端应提示「对端没有正在播放的音乐」）。
     *         true 只代表「命令已下发」，是否真的生效看 [VERIFY_DELAY_MS] 之后的复核日志。
     *
     * ## 为什么 TOGGLE 不只看 playbackState
     *
     * 国产 ROM / 部分播放器会漏报、甚至滞后上报 `playbackState`：歌在响，状态却还是
     * PAUSED/NONE。这时「playing=false」会让 TOGGLE 走 `play()`，用户按暂停反而变成
     * 从暂停处继续播放（FlymeOS 上就是这样对上不响的）。所以判据改成
     * 「会话自报 STATE_PLAYING **或** 系统级 `AudioManager.isMusicActive()`」，
     * 后者基于 STREAM_MUSIC 真实活跃度，不受播放器上报质量影响。
     *
     * PAUSE 一律无条件 `pause()`，不以任何状态判断为前提。
     */
    fun exec(action: MediaAction): Boolean {
        // 音量不走 transportControls（它没有「设绝对音量」的接口）——见 setVolumePercent / adjustVolumeSteps
        if (action.isVolume) {
            Log.w(TAG, "收到 $action 不能走 transportControls，应由音量专用入口处理")
            return false
        }
        val list = candidateList()
        if (list.isEmpty()) {
            Log.w(TAG, "收到 $action 但没有可控制的媒体会话：候选列表为空（通知使用权未生效或本机确实没有播放会话）")
            return false
        }
        // 用实时候选的第一名配合系统级信号判断「本机是否正在响」，
        // 不用 controller：它可能还指着 attach 时绑定的旧会话
        val top = list.firstOrNull()
        val audible = top?.playbackState?.state == PlaybackState.STATE_PLAYING || isMusicActive()
        val target = if (action == MediaAction.TOGGLE) {
            if (audible) MediaAction.PAUSE else MediaAction.PLAY
        } else {
            action
        }
        Log.i(TAG, "收到 $action（musicActive=$audible，候选 ${list.size} 个）→ 实际下发 $target")
        runWithRetry(list, target, 0)
        return true
    }

    /**
     * 当前可下发的候选会话，**每次都重新实时拉一遍**再按分数排序。
     *
     * 不能用 attach 时缓存的那份：播放器是随时开关的，缓存里「谁排第一」很快就会过期。
     * 实测踩过的坑：对端先开网易云（暂停态），随后才开本地播放器（真正在响），
     * 若仍用旧缓存，pause 会下发给那条已暂停的会话 —— 会话自报变成 PAUSED、
     * 看起来「校验通过」，而真正在响的播放器根本没被暂停。
     * 实时拉取失败时才退回缓存（至少还能下发），并记日志说明降级原因。
     */
    private fun candidateList(): List<MediaController> {
        val ctx = appCtx
        if (ctx == null) {
            Log.w(TAG, "实时读取候选会话失败：appCtx 为空（MediaBridge 未 attach）")
            return candidates
        }
        val manager = msm
        if (manager == null) {
            Log.w(TAG, "实时读取候选会话失败：MediaSessionManager 未就绪（通知使用权可能未授权）")
            return candidates
        }
        return try {
            rank(manager.getActiveSessions(listenerComponent(ctx))).also { candidates = it }
        } catch (e: SecurityException) {
            Log.w(TAG, "实时读取候选会话被拒：${e.message}，退回缓存 ${candidates.size} 个")
            candidates
        } catch (t: Throwable) {
            Log.w(TAG, "实时读取候选会话失败：${t.javaClass.simpleName}: ${t.message}，退回缓存 ${candidates.size} 个")
            candidates
        }
    }

    /**
     * 在候选列表上依次尝试同一条动作，并复核是否真的生效。
     *
     * 只重发同一个动作（暂停场景只发 pause、播放场景只发 play），绝不因为「看起来没生效」
     * 反向发成另一个动作 —— 那会把「暂停失败」放大成「突然开始播放」。
     */
    private fun runWithRetry(list: List<MediaController>, action: MediaAction, index: Int) {
        val limit = minOf(list.size, MAX_CANDIDATES)
        if (index >= limit) {
            Log.w(TAG, "$action 未生效：候选会话已试完（共试 $limit 个），本机播放器可能未响应 transportControls")
            return
        }
        val c = list[index]
        val pkg = c.packageName ?: "?"
        // 显式标成可空：个别 ROM 上会话存在但 transportControls 拿不到，判空后要能顺位重试
        val tc: MediaController.TransportControls? = c.transportControls
        if (tc == null) {
            Log.w(TAG, "$action 无法下发：会话 $pkg 没有 transportControls（候选 ${index + 1}/$limit），换下一个")
            runWithRetry(list, action, index + 1)
            return
        }
        try {
            when (action) {
                MediaAction.PAUSE -> tc.pause()
                MediaAction.PLAY -> tc.play()
                MediaAction.NEXT -> tc.skipToNext()
                MediaAction.PREV -> tc.skipToPrevious()
                MediaAction.STOP -> tc.stop()
                // 兜底分支：上面已把 TOGGLE 解析成 PAUSE/PLAY，音量类动作被 isVolume 提前拦掉，都不会走到这里
                MediaAction.TOGGLE, MediaAction.SET_VOLUME,
                MediaAction.VOL_UP, MediaAction.VOL_DOWN -> return
            }
            Log.i(TAG, "执行 $action → $pkg（候选 ${index + 1}/$limit）")
        } catch (t: Throwable) {
            Log.w(TAG, "执行 $action → $pkg 抛异常：${t.javaClass.simpleName}: ${t.message}，换下一个候选")
            runWithRetry(list, action, index + 1)
            return
        }

        val wantPlaying = when (action) {
            MediaAction.PAUSE -> false
            MediaAction.PLAY -> true
            // 切歌 / 停止没有可靠的判定信号，不做复核
            else -> return
        }
        main.postDelayed({
            awaitApplied(c, wantPlaying, 0L) { applied ->
                if (applied) {
                    Log.i(TAG, "$action 生效校验通过（state=${stateText(c)}，musicActive=${isMusicActive()}，pkg=$pkg）")
                    emit()
                } else {
                    Log.w(
                        TAG,
                        "$action 未确认生效（等待 ${VERIFY_TIMEOUT_MS}ms 仍无目标状态：" +
                            "state=${stateText(c)}，musicActive=${isMusicActive()}，pkg=$pkg），切换会话重试"
                    )
                    runWithRetry(list, action, index + 1)
                }
            }
        }, VERIFY_DELAY_MS)
    }

    /** 会话自报的播放态，便于日志排查；不上报时明确写「未上报」而不是空串。 */
    private fun stateText(c: MediaController): String =
        c.playbackState?.state?.toString() ?: "未上报"

    /**
     * 轮询复核动作是否真的生效，达到期望就立刻回调 true，超时才回调 false。
     *
     * 为什么要轮询而不是「250ms 看一次」：ColorOS 上网易云 `pause()` 之后 STREAM_MUSIC 要
     * 淡出/缓冲，250ms 时 `isMusicActive` 还是 true —— 一次性判定会误报「未生效」，
     * 外部测试者截图回报时容易误判成修复失败。
     *
     * 判据与 [exec] 一致：播放看「会话自报或系统级信号」，暂停只看系统级信号。
     * - 期望播放：会话自报 STATE_PLAYING **或** musicActive 为 true（任一成立即算）；
     * - 期望暂停：**只认** musicActive 变 false。
     *
     * 暂停为什么不接受「会话自报非 PLAYING」：会话可能对 `pause()` 毫无反应，
     * 也可能它本来就在暂停态（真正在响的是另一条会话）。这两种情况下 state 都会是
     * PAUSED，若拿它当证据，就会出现「日志说校验通过、耳朵里还在响」的假成功。
     * 暂停的唯一硬证据是 STREAM_MUSIC 真的不再活跃，所以这里等不到就继续轮询，
     * 超时后交给上层切下一个候选。
     */
    private fun awaitApplied(
        c: MediaController,
        wantPlaying: Boolean,
        elapsed: Long,
        done: (Boolean) -> Unit
    ) {
        val musicActive = isMusicActive()
        val state = c.playbackState?.state
        val applied = if (wantPlaying) {
            musicActive || state == PlaybackState.STATE_PLAYING
        } else {
            !musicActive
        }
        if (applied) {
            done(true)
            return
        }
        if (elapsed >= VERIFY_TIMEOUT_MS) {
            done(false)
            return
        }
        main.postDelayed({ awaitApplied(c, wantPlaying, elapsed + VERIFY_STEP_MS, done) }, VERIFY_STEP_MS)
    }

    /** 系统级 STREAM_MUSIC 是否活跃。 */
    private fun isMusicActive(): Boolean {
        val ctx = appCtx ?: return false
        val am = ctx.getSystemService(AudioManager::class.java) ?: return false
        return try {
            am.isMusicActive
        } catch (t: Throwable) {
            Log.w(TAG, "读取 musicActive 失败：${t.javaClass.simpleName}: ${t.message}")
            false
        }
    }

    // ---------------------------------------------------------------- 音量

    /**
     * 本机媒体流音量，换算成百分比 0..100；读不到返回 -1。
     *
     * 为什么是百分比而不是档位：两台机型的档位数不一样（这台 15 档、那台 25 档），
     * 传档位会出现「对端调到最大，本机只到 60%」。百分比是唯一跨机型有意义的单位。
     */
    fun currentVolumePercent(ctx: Context): Int {
        val am = ctx.getSystemService(AudioManager::class.java) ?: return -1
        return try {
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            if (max <= 0) return -1
            val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            (cur * 100.0 / max).toInt().coerceIn(0, 100)
        } catch (t: Throwable) {
            Log.w(TAG, "读取媒体音量失败：${t.javaClass.simpleName}: ${t.message}")
            -1
        }
    }

    /**
     * 把本机媒体音量设成 [percent]（0..100）。
     *
     * 百分比落到档位是**四舍五入**的，所以两端滑块会有 1~2% 的偏差，
     * UI 必须以对端回推的 `vol` 为准、不要拿自己拖到的值当真值。
     *
     * ## ColorOS 后台限制 & 档位粒度（2026-12-20 真机实测）
     *
     * 1. ColorOS（OPPO / 一加 / realme，Android 12+）后台会静默忽略 `setStreamVolume(..., 0)`：
     *    不抛异常、读回也没变化；但 `adjustStreamVolume` 的后台步进**仍然生效**（实测 60→70）。
     * 2. ColorOS 的音量刻度是 0..160、**每档 10**（`getStreamMaxVolume` = 160），不是每档 1：
     *    按 `目标 - 当前` 当步数调用 adjust 会一步冲到顶或底（曾实测只变 0% / 100%）。
     *
     * 所以这里不假设步长：静默 set 没到位就按读回值闭环逼近（[driveVolumeTo]），
     * 穿过目标取更近一侧；静默步进也不动时才退到带 `FLAG_SHOW_UI` 的兜底。
     *
     * @return false = 没设成（无音频服务 / 音量被固定 / 静默+带 UI 两条路都被拦）
     */
    fun setVolumePercent(ctx: Context, percent: Int): Boolean {
        val target = percent.coerceIn(0, 100)
        val am = ctx.getSystemService(AudioManager::class.java) ?: return false
        return try {
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            if (max <= 0) return false
            // 0 才静音；其余至少落到 1 档，否则用户拖到 3% 会被算成无声，看起来像「坏了」
            val idx = if (target == 0) 0 else ((target * max + 50) / 100).coerceIn(1, max)
            val before = streamVolume(am)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, idx, 0)
            val after = settleVolume(am, before)
            if (after == idx) {
                Log.i(TAG, "媒体音量设为 $target% → 档位 $idx/$max")
                return true
            }
            // 量化的 ROM（档位 0,10,20…）会把目标吸附到最近可达档：变了且更接近目标就接受
            if (after >= 0 && after != before &&
                kotlin.math.abs(after - idx) < kotlin.math.abs(before - idx)
            ) {
                Log.i(TAG, "媒体音量设为 $target% → 档位 $after/$max（目标 $idx 吸附到最近可达档）")
                return true
            }
            Log.w(
                TAG,
                "静默设置媒体音量未生效（$before → $after，目标 $idx/$max，$target%）：" +
                    "疑被 ROM 后台限制（ColorOS 常见），改用相对步进逼近目标"
            )
            val silent = driveVolumeTo(am, idx, withUi = false)
            if (silent.ok) {
                Log.i(TAG, "静默相对步进生效：媒体音量 $target% → 档位 ${silent.value}/$max（目标 $idx）")
                return true
            }
            Log.w(TAG, "静默相对步进也未生效（当前 ${silent.value}/$max），改用系统音量面板路径重试")
            val ui = driveVolumeTo(am, idx, withUi = true)
            Log.i(
                TAG,
                if (ui.ok) "带系统音量面板重试生效：媒体音量 $target% → 档位 ${ui.value}/$max（目标 $idx）"
                else "带系统音量面板重试仍未生效（最终档位 ${streamVolume(am)}/$max）"
            )
            ui.ok
        } catch (e: SecurityException) {
            Log.w(TAG, "设置媒体音量被拒（缺 MODIFY_AUDIO_SETTINGS 或音量被固定）：${e.message}")
            false
        } catch (t: Throwable) {
            Log.w(TAG, "设置媒体音量失败：${t.javaClass.simpleName}: ${t.message}")
            false
        }
    }

    /** 读当前媒体流档位；读取失败返回 -1（调用方按异常处理）。 */
    private fun streamVolume(am: AudioManager): Int =
        runCatching { am.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(-1)

    /**
     * 步进 / 设值后读回真实档位；没变就短等几次（系统可能异步落盘）。
     * 返回最终读到的档位（始终没变时等于 [before]）。
     */
    private fun settleVolume(am: AudioManager, before: Int): Int {
        var cur = streamVolume(am)
        if (cur != before) return cur
        repeat(VOLUME_SETTLE_TRIES) {
            runCatching { Thread.sleep(VOLUME_SETTLE_STEP_MS) }
            cur = streamVolume(am)
            if (cur != before) return cur
        }
        return cur
    }

    private data class DriveResult(val ok: Boolean, val value: Int)

    /**
     * 用相对步进闭环逼近 [target]，**不假设每步 1 档**。
     *
     * 每次 adjust 后读回真实档位：到达目标即停；穿过目标（或走到头）就停并取更近的一侧；
     * 第一次步进读回就不变视为被 ROM 拦下（`ok=false`）。
     *
     * @param withUi true 时带 `FLAG_SHOW_UI`（触发系统音量面板；社区验证可绕过 ColorOS 后台限制）
     */
    private fun driveVolumeTo(am: AudioManager, target: Int, withUi: Boolean): DriveResult {
        val flags = if (withUi) AudioManager.FLAG_SHOW_UI else 0
        val start = streamVolume(am)
        if (start < 0) return DriveResult(false, start)
        if (start == target) return DriveResult(true, start)
        var cur = start
        var best = start
        var moved = false
        var loops = 0
        while (loops < MAX_VOLUME_DRIVE_STEPS) {
            loops++
            val dir = if (target > cur) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
            val before = cur
            runCatching { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, flags) }
                .onFailure {
                    Log.w(
                        TAG,
                        "adjustStreamVolume(${if (withUi) "FLAG_SHOW_UI" else "静默"}) 异常：" +
                            "${it.javaClass.simpleName}: ${it.message}"
                    )
                    return DriveResult(false, cur)
                }
            cur = settleVolume(am, before)
            if (cur == before) break // 没动：被拦 / 到头
            moved = true
            if (kotlin.math.abs(cur - target) < kotlin.math.abs(best - target)) best = cur
            if (cur == target) return DriveResult(true, cur)
            if ((before < target && cur > target) || (before > target && cur < target)) break // 穿过目标
        }
        // 穿过目标后当前值可能比上一档更远：退回更近的一侧
        if (moved && cur != best) {
            val dir = if (best > cur) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
            val before = cur
            runCatching { am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, flags) }
            cur = settleVolume(am, before)
        }
        return DriveResult(moved && cur == best, cur)
    }

    /**
     * 把本机媒体音量**相对**调 [steps] 档（正数加、负数减）。是 #25「音量 ±1 档」的落点。
     *
     * ## 为什么不用 [setVolumePercent] 算「当前 + 一格」
     *
     * 百分比是跨机型唯一有意义的单位，但落到档位必须四舍五入：15 档机上 `100/15` 取整成 6%，
     * 连按 15 次也到不了顶；反过来 25 档机上「一格」是 4%，用百分比表达会跳格或纹丝不动。
     * 这里直接调 `adjustStreamVolume`，与用户按耳机线控音量键、按机身音量键是**同一条系统路径**，
     * 因此每次都是正好一格，也不受播放器质量影响。
     *
     * ## 为什么不带 FLAG_SHOW_UI
     *
     * 带 UI 标志会让对端屏幕因远端调音亮起系统音量条；远端操作不该在别人屏幕上叠加系统弹窗。
     * ColorOS 后台的静默 `adjustStreamVolume` 实测仍生效（被拦的是 `setStreamVolume`），
     * 所以这里默认不带，只有读回发现步进完全没动时才退到带 `FLAG_SHOW_UI` 的兜底路径。
     *
     * @param steps 正数上调、负数下调；绝对值超过 [MAX_VOLUME_STEPS] 会被夹住，0 直接返回 false
     * @return false = 一档都没调成（无音频服务 / 音量被固定 / 静默+带 UI 两条路都被拦）。
     *         已经在顶或底时系统不报错但音量不变，这里仍返回 true —— 与系统音量键按到头的手感一致，
     *         对端 UI 以回推的 `vol` 为准即可。
     */
    fun adjustVolumeSteps(ctx: Context, steps: Int): Boolean {
        val count = steps.coerceIn(-MAX_VOLUME_STEPS, MAX_VOLUME_STEPS)
        if (count == 0) {
            Log.w(TAG, "相对音量的档数为 0，忽略")
            return false
        }
        val am = ctx.getSystemService(AudioManager::class.java) ?: return false
        val direction = if (count > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        return try {
            val before = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            repeat(kotlin.math.abs(count)) {
                am.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
            }
            val after = settleVolume(am, before)
            // 到顶/到底时「没变化」是正常的；有变化就说明生效（每步降多少档由 ROM 决定，不等值比较）
            val atEdge = (count > 0 && before >= max) || (count < 0 && before <= 0)
            if (atEdge || after != before) {
                Log.i(TAG, "媒体音量相对 $count 档：$before → $after/$max")
                return true
            }
            Log.w(
                TAG,
                "静默相对调音量未生效（$before → $after，$count 档）：" +
                    "疑被 ROM 后台限制（ColorOS 常见），改用系统音量面板路径重试"
            )
            repeat(kotlin.math.abs(count)) {
                runCatching {
                    am.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
                }.onFailure { t ->
                    Log.w(TAG, "adjustStreamVolume(FLAG_SHOW_UI) 异常：${t.javaClass.simpleName}: ${t.message}")
                }
            }
            val afterUi = settleVolume(am, before)
            val ok = afterUi != before
            Log.i(
                TAG,
                if (ok) "带系统音量面板重试生效：$before → $afterUi/$max"
                else "带系统音量面板重试仍未生效（最终档位 ${streamVolume(am)}/$max）"
            )
            ok
        } catch (e: SecurityException) {
            Log.w(TAG, "相对调节媒体音量被拒（缺 MODIFY_AUDIO_SETTINGS 或音量被固定）：${e.message}")
            false
        } catch (t: Throwable) {
            Log.w(TAG, "相对调节媒体音量失败：${t.javaClass.simpleName}: ${t.message}")
            false
        }
    }

    // ---------------------------------------------------------------- 推送

    /**
     * 把当前状态交给上层（[onStateChanged]），**去重**后才会真的回调。
     *
     * 为什么要去重：`onPlaybackStateChanged` 在播放中会被播放器频繁调用（位置在走），
     * 不去重会每秒推一帧状态给对端，白白耗电耗流量。我们只关心「换歌了 / 播放暂停了」。
     */
    private fun emit() {
        val ctx = appCtx ?: return
        val s = snapshot(ctx)
        val sig = "${s.pkg}|${s.title}|${s.artist}|${s.playing}|${s.vol}"
        if (sig == lastSignature) return
        lastSignature = sig
        onStateChanged?.invoke(s)
    }

    /** 强制下一次 [emit] 一定推送（对端刚连上、需要补一次全量状态时用）。 */
    fun invalidate() {
        lastSignature = null
    }
}
