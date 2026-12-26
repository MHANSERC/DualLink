package com.duallink.app.media

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.duallink.app.MainActivity
import com.duallink.app.R
import com.duallink.proto.MediaAction
import com.duallink.proto.MediaState

/**
 * 把「本机正在控制的那台对端的播放状态」镜像成本机的一条媒体通知 + 一个本地媒体会话。
 *
 * 为什么要这么做（v1.1-beta9 灵动岛适配）：
 * 音乐控制原本只是本机界面上的几个按钮 —— 发 `/media/cmd` 给对端、收 `/media/state` 画
 * mini player。全程没有一条本地媒体通知，系统根本不知道这台机「在放歌」，于是：
 * 1. 澎湃 OS 的超级岛不认（它只接媒体通知，没有媒体通知就没有岛）；
 * 2. ColorOS 的媒体卡片 / 控制中心媒体控件也不认（同一个理由）。
 *
 * 两家 ROM 的官方「实时活动 / 流体云」接口处境完全不同：
 * - 小米：对不起，媒体场景是**免授权**的。开发者文档「六、媒体通知接入」原文是
 *   「接入媒体通知能力后，将自动上岛」——只要有标准 MediaSession + MediaStyle 通知即可，
 *   不需要申请焦点通知权限，也不需要拼 `miui.focus.param` 岛参数。
 *   （拼岛参数那条路才需要 `canShowFocus` 焦点通知权限，要开发者平台审核，本机实测
 *   `persist.sys.feature.island=1`、`notification_focus_protocol=3`，但权限位没开通，所以不走。）
 * - OPPO：流体云的音乐模板是**白名单 + 授权**路线（泛在服务 UPK 工程 + 企业开发者认证 +
 *   授权码 + 意图分配，MediaUnit 还要 7 个工作日审核），侧载应用进不去。
 *   所以这里只求「被系统当成媒体应用」——控制中心媒体卡、锁屏媒体控件、状态栏媒体胶囊
 *   都来自系统对 MediaSession 的统一渲染，同样不需要授权。
 *
 * 换句话说：**只发标准媒体通知，能上岛的系统自己会上岛**，本类不写任何厂商私有字段。
 * 这也意味着本类对旧系统无害：不支持岛的系统只会多一条普通媒体通知，行为与常见播放器一致。
 *
 * 关于「伪造播放状态是否符合规范」：小米媒体通知规范要求「必须在使用音视频播放服务时才可
 * 发送媒体通知」。DualLink 的场景是「用户在手机上远程操作另一台设备正在播放的音乐」，
 * 本机确实没有音频输出，所以这条通知只在**对端确实存在播放会话**时才发，对端没有会话
 * 就立刻撤掉（[clear]），不拿来发任何推荐/营销内容，语义上贴近「遥控器」而非「播放器」。
 */
object MediaMirror {

    /** 媒体通知渠道。IMPORTANCE_LOW：不要提示音、不弹横幅，与系统播放器的媒体通知一致。 */
    const val CHANNEL_ID = "media_mirror"

    /** 固定通知 id：镜像永远只有一条，更新即覆盖，避免对端切歌时刷出一排通知。 */
    private const val NOTIF_ID = 0x4D50 // 'MP'

    /** 通知按钮点击 → 本对象 → 宿主发帧。用显式广播收口，不依赖 MediaButtonReceiver。 */
    const val ACTION_CONTROL = "com.duallink.app.action.MEDIA_MIRROR_CONTROL"

    /** 广播里携带的 [MediaAction] 名字。 */
    const val EXTRA_ACTION = "action"

    /** 支持的传输控制。STOP 也放进去：对端退出播放器时系统会用它收敛会话。 */
    private val ACTIONS = PlaybackState.ACTION_PLAY or
        PlaybackState.ACTION_PAUSE or
        PlaybackState.ACTION_PLAY_PAUSE or
        PlaybackState.ACTION_SKIP_TO_NEXT or
        PlaybackState.ACTION_SKIP_TO_PREVIOUS or
        PlaybackState.ACTION_STOP

    @Volatile
    private var session: MediaSession? = null

    /** 按钮/系统控制回调，由宿主（LinkHub）注入成「发一帧 /media/cmd 给对端」。 */
    @Volatile
    private var command: ((MediaAction) -> Unit)? = null

    /** 当前正在镜像的状态；null = 没有可镜像的会话。 */
    @Volatile
    private var mirrored: MediaState? = null

    /** 最近一次收到帧的本机时刻，用来把「对端时间戳的进度」推进到「此刻」。 */
    @Volatile
    private var receivedAt: Long = 0L

    /**
     * 所有 MediaSession 相关操作都收敛到主线程。
     *
     * 实测踩过的坑：`/media/state` 帧是在链路**读循环线程**上分发的，那里没有 Looper，
     * 在该线程 `new MediaSession(...)` 会在构造内部 `new Handler(looper)` 时抛
     * `Attempt to read from field 'android.os.MessageQueue android.os.Looper.mQueue'
     * on a null object reference`，异常顺着读循环冒出去，直接把整条链路打断
     * （表现为「刚连上就断开、无限重连」）。所以创建、更新、撤销一律 post 到这里。
     */
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
    }

    /**
     * 装上回调并预建会话（不显示通知）。
     *
     * 之所以在 init 就建会话而不是等到第一条状态：MediaSession 的创建与 active 切换都要走
     * 系统媒体服务，放在状态到达时做会把「切歌瞬间的岛」推迟一两百毫秒，观感就是先闪一下
     * 普通通知再变岛。预建没有副作用 —— 未 active 的会话系统完全不看。
     */
    fun install(ctx: Context, onCommand: (MediaAction) -> Unit) {
        command = onCommand
        ensureChannel(ctx)
    }

    /** 是否有可镜像的会话（供 UI/调试判断当前是不是挂着一座岛）。 */
    fun hasSession(): Boolean = mirrored?.hasSession == true

    /**
     * 用对端最新状态刷新镜像。对端没有播放会话时等价于 [clear]。
     *
     * 幂等：同一份状态重复调只是再 notify 一次（`setOnlyAlertOnce` 保证不闪不响）。
     */
    fun sync(ctx: Context, state: MediaState) {
        val app = ctx.applicationContext
        runOnMain { syncOnMain(app, state) }
    }

    private fun syncOnMain(ctx: Context, state: MediaState) {
        if (state.pkg == ctx.packageName) {
            // 防御层：正常链路下对端不会把「本应用」报成播放源，但一旦出现镜像回环
            // （本机镜像会话被 MediaBridge 当成播放器），这里直接吞掉，不往岛上写第二轮。
            return
        }
        if (!state.hasSession) {
            clearOnMain(ctx)
            return
        }
        val s = ensureSession(ctx) ?: return
        mirrored = state
        receivedAt = SystemClock.elapsedRealtime()

        s.setMetadata(buildMetadata(state))
        s.setPlaybackState(buildPlaybackState(state))
        // 只有真的在放才置 active：active 的会话会被系统的媒体推荐/音量键路由接管，
        // 长期挂着一个暂停态的 active 会话，会让本机自己的播放器抢不到音量键。
        // （此前这里无条件置 true，对端暂停后本机媒体焦点仍被镜像会话占着，表现就是
        // 「本机锁在音乐播放状态」；与上面注释的意图不一致，这里修正为跟随播放态。）
        s.isActive = state.playing

        notify(ctx, state)
    }

    /**
     * 撤掉镜像：链路断开、对端会话消失、本机音乐控制关掉时都要调。
     *
     * 保留 session 对象（只置非 active），下次 sync 免去重建开销；[release] 才真正释放。
     */
    fun clear(ctx: Context) {
        val app = ctx.applicationContext
        runOnMain { clearOnMain(app) }
    }

    private fun clearOnMain(ctx: Context) {
        mirrored = null
        session?.let {
            it.isActive = false
            it.setPlaybackState(
                PlaybackState.Builder()
                    .setState(PlaybackState.STATE_NONE, 0L, 0f)
                    .build()
            )
        }
        runCatching { ctx.getSystemService(NotificationManager::class.java)?.cancel(NOTIF_ID) }
        // 会话本身留着：频繁 release/重建会让系统媒体服务反复重扫会话表，
        // 在 ColorOS 上表现为控制中心媒体卡「闪一下又空掉」。
    }

    /** 彻底释放（进程退出前调用，或不打算再用镜像时）。 */
    fun release() {
        mirrored = null
        command = null
        runOnMain {
            session?.let {
                it.isActive = false
                runCatching { it.release() }
            }
            session = null
        }
    }

    /** 通知按钮 / 系统传输控制的统一入口。 */
    fun dispatch(action: MediaAction) {
        val cb = command ?: return
        runCatching { cb(action) }
    }

    // ---------------------------------------------------------------- 内部实现

    private fun ensureSession(ctx: Context): MediaSession? {
        session?.let { return it }
        val created = runCatching { MediaSession(ctx.applicationContext, "DualLinkMirror") }
            .getOrElse { return null }
        created.setCallback(object : MediaSession.Callback() {
            // 系统媒体控制器（通知按钮、锁屏、耳机按键、控制中心）按下时都会回到这里，
            // 一律转成对端指令 —— 本机没有真实播放器，本地执行没有意义。
            override fun onPlay() = dispatch(MediaAction.PLAY)
            override fun onPause() = dispatch(MediaAction.PAUSE)
            override fun onStop() = dispatch(MediaAction.STOP)
            override fun onSkipToNext() = dispatch(MediaAction.NEXT)
            override fun onSkipToPrevious() = dispatch(MediaAction.PREV)

            override fun onPlayFromMediaId(mediaId: String?, extras: android.os.Bundle?) {
                dispatch(MediaAction.PLAY)
            }

            override fun onMediaButtonEvent(intent: Intent): Boolean {
                // 交给系统默认的 keycode→callback 分发，不自己解析，避免双触发。
                return super.onMediaButtonEvent(intent)
            }
        }, mainHandler)
        session = created
        return created
    }

    private fun buildMetadata(s: MediaState): MediaMetadata {
        val b = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, s.title.ifEmpty { s.app })
            .putString(MediaMetadata.METADATA_KEY_ARTIST, s.artist)
            .putString(MediaMetadata.METADATA_KEY_ALBUM, s.album)
        if (s.dur > 0) b.putLong(MediaMetadata.METADATA_KEY_DURATION, s.dur)
        // 没有封面数据（协议里不带 artwork，见 MediaPayload 的说明）：不设 ALBUM_ART，
        // 系统会退回应用图标 —— 比硬塞一张错图更诚实。
        return b.build()
    }

    private fun buildPlaybackState(s: MediaState): PlaybackState {
        val state = if (s.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        return PlaybackState.Builder()
            .setActions(ACTIONS)
            .setState(
                state,
                positionOf(s),
                if (s.playing) 1f else 0f,
                SystemClock.elapsedRealtime(),
            )
            .build()
    }

    /**
     * 播放进度估算。
     *
     * `/media/state` 里的 pos 是**对端采样那一刻**的进度，帧到本机还有几十毫秒到几百毫秒的
     * 链路延迟；直接拿 pos 当「现在」会让岛上进度条每次都往回跳一小格。所以按「收到帧之后
     * 过了多久」补上，正在播放时速度 1x，暂停时钉在 pos 上。
     */
    private fun positionOf(s: MediaState): Long {
        if (!s.playing) return s.pos
        val sinceReceive = (SystemClock.elapsedRealtime() - receivedAt).coerceAtLeast(0L)
        val advanced = s.pos + sinceReceive
        return if (s.dur > 0) advanced.coerceAtMost(s.dur) else advanced
    }

    private fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        val ch = NotificationChannel(
            CHANNEL_ID,
            "对端播放控制",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "镜像对端正在播放的音乐，用于状态栏/锁屏/灵动岛展示与控制"
            setShowBadge(false)
            enableVibration(false)
            setSound(null, null)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        nm.createNotificationChannel(ch)
    }

    private fun notify(ctx: Context, s: MediaState) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val sec = session ?: return
        ensureChannel(ctx)

        val title = s.title.ifEmpty { s.app.ifEmpty { "对端播放" } }
        val subtitle = listOf(s.artist, s.app)
            .filter { it.isNotBlank() }
            .joinToString(" · ")

        val openApp = PendingIntent.getActivity(
            ctx,
            0,
            Intent(ctx, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = Notification.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_music_note)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setSubText(s.app.ifBlank { "DualLink" })
            .setContentIntent(openApp)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            // 播放中才常驻：暂停态允许用户左右滑掉（滑掉后下一次状态变化会自动重建）。
            .setOngoing(s.playing)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(action(ctx, MediaAction.PREV, R.drawable.ic_skip_previous, "上一首", 1))
            .addAction(
                if (s.playing) action(ctx, MediaAction.PAUSE, R.drawable.ic_pause, "暂停", 2)
                else action(ctx, MediaAction.PLAY, R.drawable.ic_play, "播放", 2)
            )
            .addAction(action(ctx, MediaAction.NEXT, R.drawable.ic_skip_next, "下一首", 3))
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(sec.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )

        runCatching { nm.notify(NOTIF_ID, builder.build()) }
    }

    private fun action(
        ctx: Context,
        cmd: MediaAction,
        iconRes: Int,
        label: String,
        code: Int,
    ): Notification.Action {
        val intent = Intent(ctx, MediaMirrorReceiver::class.java)
            .setAction(ACTION_CONTROL)
            .putExtra(EXTRA_ACTION, cmd.name)
        val pi = PendingIntent.getBroadcast(
            ctx,
            code,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Action.Builder(
            Icon.createWithResource(ctx, iconRes),
            label,
            pi,
        ).build()
    }
}

/**
 * 镜像通知按钮的接收器。
 *
 * 用显式广播而不是 `MediaButtonReceiver`：后者要靠 `ACTION_MEDIA_BUTTON` 的优先级与
 * 系统分发竞争，在这类「本机没有真实播放器」的场景里会被别的播放器抢走；
 * 显式 Intent + 同应用 PendingIntent 则一定送到这里。
 */
class MediaMirrorReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != MediaMirror.ACTION_CONTROL) return
        val raw = intent.getStringExtra(MediaMirror.EXTRA_ACTION) ?: return
        val cmd = MediaAction.parse(raw) ?: return
        MediaMirror.dispatch(cmd)
    }
}
