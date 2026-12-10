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
    SET_VOLUME;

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
     * 动作参数，目前只有 [MediaAction.SET_VOLUME] 用：目标音量百分比 0..100。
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
