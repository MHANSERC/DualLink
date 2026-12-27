package com.duallink.app.model

import com.duallink.proto.MediaWakeApp

/**
 * 「唤醒对端音乐软件」的纯逻辑策略（2026-12-27）。
 *
 * 语义：每台手机**各自**设置「本机允许被对端唤醒的音乐软件」列表，只把列表（包名 + 展示名）
 * 单向同步给对端，用于在对端音乐控制卡片上画出对应按钮；对端点按钮只带包名请求，
 * 本机校验包名在自己列表里才启动——对端不能借这个帧启动任意应用。
 *
 * 为什么单独抽出来：唤醒请求的放行判定与列表清洗都是**安全相关**的判据，
 * 必须能脱离 Android 单测；LinkHub 只负责取本机状态、调这里的函数、按结果发帧或回执。
 */

/** 唤醒请求被拒绝的原因（[reason] 直接进回执给对端展示，也是本机日志文案）。 */
enum class MediaWakeReject(val reason: String) {
    /** 对端未被允许控制本机音乐（本机总开关关 / 方向不允许）。 */
    NOT_AUTHORIZED("对端未开启音乐控制或方向不允许"),

    /** 请求里的包名为空、超长或含非法字符。 */
    BAD_PKG("应用包名非法"),

    /** 本机一个可被唤醒的音乐软件都没设置（列表为空）。 */
    NO_TARGET("本机尚未设置可被唤醒的音乐软件"),

    /** 请求的包名不在本机允许唤醒的列表里（两端列表尚未同步 / 被篡改）。 */
    NOT_IN_LIST("该应用不在本机允许唤醒的列表里"),
}

/** 唤醒目标包名长度上限（安卓包名实际远短于此，留足余量防异常报文）。 */
const val MEDIA_WAKE_PKG_MAX = 256

/** 应用展示名长度上限。 */
const val MEDIA_WAKE_APP_MAX = 128

/** 唤醒请求 id 长度上限。 */
const val MEDIA_LAUNCH_ID_MAX = 64

/** 回执原因长度上限。 */
const val MEDIA_LAUNCH_REASON_MAX = 120

/** 本机最多允许设置多少个可被唤醒的音乐软件（对端最多显示这么多按钮）。 */
const val MEDIA_WAKE_MAX_APPS = 8

/**
 * 安卓包名格式：至少两段、首段字母开头，只允许字母 / 数字 / 下划线 / 点。
 */
private val PKG_REGEX = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+$")

/** 是不是一个合法的安卓包名（空串不算）。 */
fun isValidWakePkg(pkg: String): Boolean {
    val p = pkg.trim()
    return p.isNotEmpty() && p.length <= MEDIA_WAKE_PKG_MAX && PKG_REGEX.matches(p)
}

/**
 * 清洗对端同步来的「可唤醒列表」：丢掉非法包名、按包名去重（保留先出现的）、
 * 展示名去掉控制字符并截断、最多留 [MEDIA_WAKE_MAX_APPS] 个。
 *
 * 对端发来的列表只用于画按钮与展示名字，但包名之后会原样进 `/media/launch` 的校验，
 * 先在这里收紧一遍，避免把脏数据存进内存或画到界面上。
 */
fun sanitizeWakeApps(apps: List<MediaWakeApp>): List<MediaWakeApp> {
    val seen = HashSet<String>()
    val out = ArrayList<MediaWakeApp>()
    for (a in apps) {
        val pkg = a.pkg.trim()
        if (!isValidWakePkg(pkg)) continue
        if (!seen.add(pkg)) continue
        val app = a.app.trim()
            .filter { !it.isISOControl() }
            .take(MEDIA_WAKE_APP_MAX)
        out.add(MediaWakeApp(pkg, app))
        if (out.size >= MEDIA_WAKE_MAX_APPS) break
    }
    return out
}

/**
 * 判定对端唤醒请求能不能执行：`null` = 放行，否则返回拒绝原因。
 *
 * 判定顺序固定：先看授权（没被允许控制音乐的直接拒），再看请求包名合法性，
 * 再看本机列表是否为空，最后看请求包名是否在本机允许列表里。
 *
 * @param requestPkg 对端 `/media/launch` 帧里带的包名
 * @param allowedPkgs 本机配置的可被唤醒列表里的包名（`mediaWakeApps.map { it.pkg }`）
 * @param peerAllowed 本机是否允许对端控制本机音乐（`peerMayControlMe(...)`）
 */
fun mediaWakeRejectReason(
    requestPkg: String,
    allowedPkgs: Collection<String>,
    peerAllowed: Boolean,
): MediaWakeReject? {
    if (!peerAllowed) return MediaWakeReject.NOT_AUTHORIZED
    val req = requestPkg.trim()
    if (!isValidWakePkg(req)) return MediaWakeReject.BAD_PKG
    val allowed = allowedPkgs.map { it.trim() }.filter { it.isNotEmpty() }
    if (allowed.isEmpty()) return MediaWakeReject.NO_TARGET
    if (allowed.none { it == req }) return MediaWakeReject.NOT_IN_LIST
    return null
}
