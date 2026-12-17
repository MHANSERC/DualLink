package com.duallink.proto

/**
 * 通知载荷（方案 §5.3）。
 *
 * 刻意保持扁平 —— actions 数组（快捷回复）留到 M3，届时再升级序列化方案。
 */
data class NotifPayload(
    val id: String,
    val pkg: String,
    val app: String,
    val title: String,
    val text: String,
    val big: String = "",
    val cat: String = "",
    val ts: Long = 0L,
    val dismissible: Boolean = true,
    /**
     * 会话头像：聊天软件通知大图标（Notification.EXTRA_LARGE_ICON）压成的小图，
     * Base64(PNG) 字符串，缺省/空串表示没有头像（非聊天软件或旧版对端）。
     * 接收端把它合成到来源 App 图标右下角角标位置，避免新增二进制协议字段。
     */
    val avatar: String = "",
    /**
     * 来源 App 图标：发送端把来源应用图标压成的小图（Base64 PNG），缺省/空串表示未携带（旧版对端）。
     * 接收端本机没装来源 App（如备用机没装微信）时用它兜底，避免回退成 DualLink 自己的图标。
     */
    val appIcon: String = "",
) {

    fun toJson(): String = JsonFlat.encode(
        linkedMapOf(
            "id" to id,
            "pkg" to pkg,
            "app" to app,
            "title" to title,
            "text" to text,
            "big" to big,
            "cat" to cat,
            "ts" to ts,
            "dismissible" to dismissible,
            "avatar" to avatar,
            "appIcon" to appIcon,
        )
    )

    /**
     * 去重键。
     *
     * 必须带 ts：同一个通知被「更新」时（QQ/微信收到新消息会复用同一个通知 key，
     * 只改内容并把 postTime 往后推），key 不变但 ts 会变。
     * 如果只用 pkg|id，第二条消息就会被当成重复帧丢掉 —— 实测踩过。
     */
    fun dedupKey(): String = "$pkg|$id|$ts"

    companion object {
        fun fromJson(json: String): NotifPayload {
            val m = JsonFlat.decode(json)
            return NotifPayload(
                id = m.str("id"),
                pkg = m.str("pkg"),
                app = m.str("app"),
                title = m.str("title"),
                text = m.str("text"),
                big = m.str("big"),
                cat = m.str("cat"),
                ts = m.long("ts"),
                dismissible = m.bool("dismissible", true),
                // 旧版对端不带 avatar / appIcon 字段：缺省空串，接收端按「无头像 / 回退图标」处理
                avatar = m.str("avatar"),
                appIcon = m.str("appIcon"),
            )
        }
    }
}

// ---------------------------------------------------------------- 取值助手

internal fun Map<String, Any?>.str(key: String, def: String = ""): String =
    when (val v = this[key]) {
        null -> def
        is String -> v
        else -> v.toString()
    }

internal fun Map<String, Any?>.long(key: String, def: Long = 0L): Long =
    when (val v = this[key]) {
        null -> def
        is Long -> v
        is Number -> v.toLong()
        is String -> v.toLongOrNull() ?: def
        else -> def
    }

internal fun Map<String, Any?>.bool(key: String, def: Boolean = false): Boolean =
    when (val v = this[key]) {
        null -> def
        is Boolean -> v
        is String -> v.equals("true", ignoreCase = true)
        else -> def
    }
