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
