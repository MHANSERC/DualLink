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
import com.duallink.proto.MediaAction
import com.duallink.proto.MediaState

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

    /** 状态变化回调（元数据或播放态变了才触发，位置变化不触发）。 */
    @Volatile
    var onStateChanged: ((MediaState) -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())

    private var appCtx: Context? = null
    private var msm: MediaSessionManager? = null
    private var controller: MediaController? = null

    private var sessionListener: MediaSessionManager.OnActiveSessionsChangedListener? = null

    /** 音量监听（音量不是播放器通知我们的，得自己盯系统设置）。 */
    private var volumeObserver: ContentObserver? = null

    /** 上一次广播出去的状态签名，用来压掉重复推送。 */
    private var lastSignature: String? = null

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
            override fun onChange(selfChange: Boolean) = emit()
            override fun onChange(selfChange: Boolean, uri: Uri?) {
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
        val best = pick(list.orEmpty())
        if (best?.sessionToken == controller?.sessionToken) {
            emit()
            return
        }
        unbindController()
        controller = best
        if (best != null) {
            runCatching { best.registerCallback(controllerCallback, main) }
            Log.i(TAG, "接管会话：${best.packageName}")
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
     * 挑「最该被控制」的会话。
     *
     * 打分而不是「取第一个」：列表顺序由系统给，不保证正在播的那个排前面。
     * 正在播 > 缓冲/切歌中 > 暂停 > 其他；同分时带标题的优先，再同分取最近更新的。
     */
    private fun pick(list: List<MediaController>): MediaController? {
        fun score(c: MediaController): Int {
            val state = c.playbackState?.state ?: return 0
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

        return list
            .filter { it.playbackState != null }
            .maxWithOrNull(
                compareBy<MediaController> { score(it) }
                    .thenBy { it.playbackState?.lastPositionUpdateTime ?: 0L }
            )
            ?.takeIf { score(it) > 0 }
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
        return try {
            val pm = ctx.packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        } catch (t: Throwable) {
            pkg
        }
    }

    // ---------------------------------------------------------------- 下命令

    /**
     * 执行一条媒体指令。
     *
     * @return false 表示当前没有可控制的会话（对端应提示「对端没有正在播放的音乐」）
     */
    fun exec(action: MediaAction): Boolean {
        val c = controller
        if (c == null) {
            Log.w(TAG, "收到 $action 但没有活动会话")
            return false
        }
        val tc = c.transportControls ?: return false
        val playing = c.playbackState?.state == PlaybackState.STATE_PLAYING
        try {
            when (action) {
                MediaAction.TOGGLE -> if (playing) tc.pause() else tc.play()
                MediaAction.PLAY -> tc.play()
                MediaAction.PAUSE -> tc.pause()
                MediaAction.NEXT -> tc.skipToNext()
                MediaAction.PREV -> tc.skipToPrevious()
                MediaAction.STOP -> tc.stop()
                // 音量不走 transportControls（它没有「设绝对音量」的接口）——见 setVolumePercent
                MediaAction.SET_VOLUME -> return false
            }
            Log.i(TAG, "执行 $action（当前 playing=$playing，pkg=${c.packageName}）")
            return true
        } catch (t: Throwable) {
            Log.w(TAG, "执行 $action 失败：${t.javaClass.simpleName}: ${t.message}")
            return false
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
     * @return false = 没设成（无音频服务 / 音量被固定 / 缺 MODIFY_AUDIO_SETTINGS）
     */
    fun setVolumePercent(ctx: Context, percent: Int): Boolean {
        val target = percent.coerceIn(0, 100)
        val am = ctx.getSystemService(AudioManager::class.java) ?: return false
        return try {
            val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            if (max <= 0) return false
            // 0 才静音；其余至少落到 1 档，否则用户拖到 3% 会被算成无声，看起来像「坏了」
            val idx = if (target == 0) 0 else ((target * max + 50) / 100).coerceIn(1, max)
            am.setStreamVolume(AudioManager.STREAM_MUSIC, idx, 0)
            Log.i(TAG, "媒体音量设为 $target% → 档位 $idx/$max")
            true
        } catch (e: SecurityException) {
            Log.w(TAG, "设置媒体音量被拒（缺 MODIFY_AUDIO_SETTINGS 或音量被固定）：${e.message}")
            false
        } catch (t: Throwable) {
            Log.w(TAG, "设置媒体音量失败：${t.javaClass.simpleName}: ${t.message}")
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
