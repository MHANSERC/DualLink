package com.duallink.proto

/**
 * 音乐播放控制（方案 §5.8）。
 *
 * 和通知镜像的关系：**完全独立**。通知有一套三层方向开关，音乐控制有另一套。
 * 用户可能只想同步通知、不想让对端动自己的音乐（反之亦然）。
 *
 * 为什么只做「传输控制」不做 seek / 进度拖动：
 * 各家的 MediaSession 实现质量参差，seek 在部分国产音乐 App 上会跳成 0，
 * 而播放/暂停/切歌是所有播放器都严格实现的。v1 只做确定能用的部分。
 *
 * 音量为什么后来又能做了（v2）：
 * 音量**不走** MediaSession 的 transportControls（那上面根本没有设绝对音量的接口，
 * 只有 adjustVolume 的相对方向，且是否生效取决于播放器自己实现的 VolumeProvider）。
 * 音量走对端系统的 `AudioManager` 媒体流 —— 这是系统级能力，与前台是哪个播放器无关，
 * 只要不是被固定音量（如部分 HDMI / 绝对音量设备）就能设。因此它不依赖播放器质量，
 * 可以放心加。含义要说清楚：调的是**对端手机的媒体音量**，不是播放器内部的音量条。
 */
enum class MediaAction {
    TOGGLE,   // 播放/暂停切换 —— 手表上那个「万能键」
    PLAY,
    PAUSE,
    NEXT,
    PREV,
    STOP,

    /** 设绝对音量：读 [MediaCmd.value]（0..100 百分比）。不依赖播放会话是否存在。 */
    SET_VOLUME,

    /**
     * 音量相对上调 N 档：档数读 [MediaCmd.value]，缺省/非法值按 1 档。
     *
     * 为什么在绝对百分比之外还要这一对动作 —— 百分比落到档位是四舍五入的，
     * 而两端档位数往往不同（这台 15 档、那台 25 档）：用 `SET_VOLUME(当前 + 100/max)`
     * 表达「一格」，在 15 档机上 100/15 取整成 6%，连按 15 次也到不了顶。
     * 本动作落到对端的 `AudioManager.adjustStreamVolume(STREAM_MUSIC, ADJUST_RAISE)`，
     * 与用户按耳机线控音量键是同一条系统路径，因此永远是「正好一格」。
     */
    VOL_UP,

    /** 音量相对下调 N 档：语义同 [VOL_UP]，方向相反。 */
    VOL_DOWN;

    /**
     * 是否音量类动作。
     *
     * 音量类都**不走** transportControls：那上面没有设绝对音量的接口，
     * `adjustVolume` 是否生效还取决于播放器自己实现的 VolumeProvider。
     * 收端据此分流到系统音频流，不再到处写 `== SET_VOLUME` 的比较。
     */
    val isVolume: Boolean get() = this == SET_VOLUME || this == VOL_UP || this == VOL_DOWN

    /** 是否「按档」的相对音量动作（[MediaCmd.value] 表示档数而不是百分比）。 */
    val isStep: Boolean get() = this == VOL_UP || this == VOL_DOWN

    companion object {
        /** 解析失败返回 null，由调用方决定记日志还是忽略（不要抛异常炸掉链路）。 */
        fun parse(raw: String): MediaAction? =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
    }
}

/** `/media/cmd` 的消息体。 */
data class MediaCmd(
    val action: MediaAction,
    val ts: Long = 0L,
    /**
     * 动作参数。两种口径，按 [MediaAction] 区分：
     * - [MediaAction.SET_VOLUME]：目标音量**百分比** 0..100；
     * - [MediaAction.VOL_UP] / [MediaAction.VOL_DOWN]：**档数**（≥1），缺省/非法值按 1 档。
     *
     * 缺省 -1 = 该动作不需要参数（旧端发来的报文里没有这个字段，解析即得 -1）。
     */
    val value: Int = -1,
) {
    fun toJson(): String = JsonFlat.encode(
        linkedMapOf(
            "action" to action.name,
            "ts" to ts,
            "value" to value,
        )
    )

    companion object {
        fun fromJson(json: String): MediaCmd {
            val m = JsonFlat.decode(json)
            val raw = m.str("action")
            val action = MediaAction.parse(raw)
                ?: throw ProtocolException("未知媒体动作：$raw")
            return MediaCmd(
                action = action,
                ts = m.long("ts"),
                value = m.long("value", -1L).toInt(),
            )
        }
    }
}

/**
 * `/media/state` 的消息体。
 *
 * 为什么要推状态而不只是单向发命令：对端要能画出「正在播放什么」的 mini player，
 * 否则用户只能盲按，不知道控制的是哪台机、哪首歌。
 *
 * `title` 为空表示**对端当前没有可控制的播放会话**，UI 要据此显示「暂无播放」。
 */
data class MediaState(
    val pkg: String = "",
    val app: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val playing: Boolean = false,
    val pos: Long = 0L,
    val dur: Long = 0L,
    val ts: Long = 0L,
    /**
     * 对端媒体音量百分比 0..100（不是档位，档位数各机型不同，跨机型只有百分比有意义）。
     * `-1` = 旧版本没上报，UI 要显示「尚未上报」而不是当成 0%。
     * 独立于播放会话：没在放歌也会推，这样对端能先把音量摆好再点播放。
     */
    val vol: Int = -1,
) {
    /** 有没有可控制的东西（用来区分「没在放歌」和「在放但没元数据」）。 */
    val hasSession: Boolean get() = pkg.isNotEmpty()

    fun toJson(): String = JsonFlat.encode(
        linkedMapOf(
            "pkg" to pkg,
            "app" to app,
            "title" to title,
            "artist" to artist,
            "album" to album,
            "playing" to playing,
            "pos" to pos,
            "dur" to dur,
            "ts" to ts,
            "vol" to vol,
        )
    )

    companion object {
        fun fromJson(json: String): MediaState {
            val m = JsonFlat.decode(json)
            return MediaState(
                pkg = m.str("pkg"),
                app = m.str("app"),
                title = m.str("title"),
                artist = m.str("artist"),
                album = m.str("album"),
                playing = m.bool("playing"),
                pos = m.long("pos"),
                dur = m.long("dur"),
                ts = m.long("ts"),
                vol = m.long("vol", -1L).toInt(),
            )
        }
    }
}

/**
 * 一个「可被唤醒的音乐软件」条目（2026-12-27）：包名 + 展示名。
 *
 * 为什么同时带**包名**和展示名：包名是安卓生态的稳定标识，对端按包名拉起本机应用；
 * 展示名是对方手机上看到的应用名，用于按钮文案（对方本机若能解析到同包名应用，
 * 以对方本机解析出的名字为准，解析不到才退回这里的 `app`）。
 */
data class MediaWakeApp(
    val pkg: String = "",
    val app: String = "",
)

/**
 * `/media/wake` 的消息体：本机「可被对端唤醒的音乐软件」列表（2026-12-27）。
 *
 * 语义（与最初版本的单目标共享不同，2026-12-27 下午按用户要求改为**各自设置**）：
 * - 每个手机**各自**设置自己的列表（本机允许被对端拉起的应用），只把列表单向同步给对端，
 *   用于在对端的音乐控制卡片上画出对应按钮——两端的按钮控制的应用可以完全不同；
 * - 对端只拿到「名字 + 包名」用于显示，不能改本机的列表；点按钮时只带包名请求，
 *   由本机校验包名在自己列表里才启动（见 app 侧 `mediaWakeRejectReason`）。
 *
 * 传输格式：`JsonFlat` 只支持扁平值，列表压成一个字符串字段 `apps`——
 * 条目之间用 `\n` 分隔，包名与展示名之间用 `\u0001` 分隔（包名/展示名里不会出现这两个字符）。
 * `ts` 仅作诊断（这次列表是什么时候改的），不参与任何合并判断。
 */
data class MediaWakeList(
    val apps: List<MediaWakeApp> = emptyList(),
    val ts: Long = 0L,
) {
    fun toJson(): String = JsonFlat.encode(
        linkedMapOf(
            "apps" to apps.joinToString("\n") { "${it.pkg}\u0001${it.app}" },
            "ts" to ts,
        )
    )

    companion object {
        /** 单帧最多接受多少个条目（本机 UI 上限更小，见 app 侧 MEDIA_WAKE_MAX_APPS；这里只防异常报文）。 */
        const val MAX_APPS = 16

        /**
         * 解析 `/media/wake`。格式不对的行（没有分隔符、包名为空）直接跳过而不是整帧报错；
         * 同包名重复时保留第一次出现的那条；超过 [MAX_APPS] 截断。
         */
        fun fromJson(json: String): MediaWakeList {
            val m = JsonFlat.decode(json)
            val raw = m.str("apps")
            val seen = HashSet<String>()
            val out = ArrayList<MediaWakeApp>()
            for (line in raw.split('\n')) {
                if (line.isEmpty()) continue
                val i = line.indexOf('\u0001')
                if (i <= 0) continue
                val pkg = line.substring(0, i).trim()
                if (pkg.isEmpty() || !seen.add(pkg)) continue
                val app = line.substring(i + 1).trim()
                out.add(MediaWakeApp(pkg, app))
                if (out.size >= MAX_APPS) break
            }
            return MediaWakeList(apps = out, ts = m.long("ts"))
        }
    }
}

/**
 * `/media/launch` 的消息体：请求对端启动它列表里的某个音乐软件。
 *
 * `pkg` 必须在本机（接收端）自己配置的可唤醒列表里（见 app 侧 `mediaWakeRejectReason`）——
 * 对端不能借这个帧启动任意应用，只能启动本机用户自己勾选过的那些；
 * `id` 用于把回执和请求对上（`/media/launch/ack` 原样带回）。
 */
data class MediaLaunchReq(
    val id: String = "",
    val pkg: String = "",
    val ts: Long = 0L,
) {
    fun toJson(): String = JsonFlat.encode(
        linkedMapOf(
            "id" to id,
            "pkg" to pkg,
            "ts" to ts,
        )
    )

    companion object {
        fun fromJson(json: String): MediaLaunchReq {
            val m = JsonFlat.decode(json)
            return MediaLaunchReq(
                id = m.str("id").trim(),
                pkg = m.str("pkg").trim(),
                ts = m.long("ts"),
            )
        }
    }
}

/** `/media/launch/ack` 的消息体：对端对唤醒请求的回执（`ok=false` 时 `reason` 是给用户看的原因）。 */
data class MediaLaunchAck(
    val id: String = "",
    val ok: Boolean = false,
    val reason: String = "",
) {
    fun toJson(): String = JsonFlat.encode(
        linkedMapOf(
            "id" to id,
            "ok" to ok,
            "reason" to reason,
        )
    )

    companion object {
        fun fromJson(json: String): MediaLaunchAck {
            val m = JsonFlat.decode(json)
            return MediaLaunchAck(
                id = m.str("id").trim(),
                ok = m.bool("ok"),
                reason = m.str("reason").trim(),
            )
        }
    }
}
