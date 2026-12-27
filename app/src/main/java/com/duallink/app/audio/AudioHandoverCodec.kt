package com.duallink.app.audio

import com.duallink.proto.JsonFlat

/**
 * 蓝牙耳机流转（2026-12-27，手动一键流转）的原因码与文案。
 *
 * 协议上只传短码，不传长句：日志与界面统一用 [text] 翻译，避免两端文案漂移；
 * 收到不认识的原因码时原样展示，不吞掉（否则排查时只剩一句「失败」）。
 */
object AudioReason {
    const val OK = "ok"

    /** 对端模块停用或开关未开。 */
    const val PEER_DISABLED = "peer_disabled"

    /** 对端没有配对该耳机。 */
    const val NOT_PAIRED = "not_paired"

    /** 拉取请求指定的耳机当前没连在持有方（对端）上。 */
    const val NOT_CONNECTED = "not_connected"

    /** 本机 / 对端正忙（同一时刻只允许一个流转或确认）。 */
    const val BUSY = "busy"

    /** 对端用户点了拒绝。 */
    const val DENIED = "denied"

    /** 对端用户超时未确认（自动拒绝）。 */
    const val CONFIRM_TIMEOUT = "confirm_timeout"

    /** 蓝牙未开启 / 没有适配器 / 代理未就绪。 */
    const val NO_BT = "no_bt"

    /** 缺 BLUETOOTH_CONNECT / BLUETOOTH_SCAN 权限。 */
    const val NO_PERMISSION = "no_permission"

    /** 发起端断开本机耳机失败（A2DP / HFP 没断掉）。 */
    const val RELEASE_FAILED = "release_failed"

    /** 接管端 connect 之后超时未连上 / 未收到 STATE_CONNECTED。 */
    const val CONNECT_TIMEOUT = "connect_timeout"

    /** 接管端 connect 反射返回 false。 */
    const val CONNECT_FAILED = "connect_failed"

    /** 链路中途断开。 */
    const val LINK_LOST = "link_lost"

    /** 本机策略关闭（模块停用 / 开关关掉）导致中止。 */
    const val ABORTED = "aborted"

    /** 请求参数非法（id / MAC 不合法）。 */
    const val ARG_INVALID = "arg_invalid"

    fun text(reason: String): String = when (reason) {
        OK -> "成功"
        PEER_DISABLED -> "对端未开启耳机流转（模块停用或开关关闭）"
        NOT_PAIRED -> "对端没有配对该耳机"
        NOT_CONNECTED -> "对端当前没有连着该耳机"
        BUSY -> "有一端正在流转，请稍后重试"
        DENIED -> "对端用户拒绝"
        CONFIRM_TIMEOUT -> "对端超时未确认"
        NO_BT -> "蓝牙未开启或蓝牙服务未就绪"
        NO_PERMISSION -> "缺少蓝牙权限（BLUETOOTH_CONNECT）"
        RELEASE_FAILED -> "本机断开耳机失败"
        CONNECT_TIMEOUT -> "对端连接耳机超时"
        CONNECT_FAILED -> "对端蓝牙栈拒绝连接"
        LINK_LOST -> "链路已断开"
        ABORTED -> "本机已关闭耳机流转，流转中止"
        ARG_INVALID -> "请求参数不合法"
        else -> reason.ifBlank { "未知原因" }
    }
}

/**
 * 蓝牙耳机流转的帧体编解码（纯逻辑，不依赖 Android）。
 *
 * 四条消息（宿主静态路由，与 GuardConfirm 同思路）：
 * - `/audio/handover/req`    S→D  {"id","mac","name","ts"}   发起端请对端接管耳机
 * - `/audio/handover/ack`    D→S  {"id","accept","reason"}   对端确认（允许 / 拒绝及原因）
 * - `/audio/handover/go`     S→D  {"id"}                     发起端已释放耳机，请对端现在 connect
 * - `/audio/handover/result` D→S  {"id","ok","reason"}       对端接管结果（成功 / 失败原因）
 *
 * 只传「耳机标识 + 结果」，不传任何可执行内容；MAC 以明文放在已加密的 V3 帧里，
 * 落日志前一律走 `LinkHub.maskedMac`。畸形输入一律返回 null，由调用方记日志丢弃、不抛异常。
 */
object AudioHandoverCodec {

    const val MAX_ID_LEN = 64
    const val MAX_NAME_LEN = 64
    const val MAX_REASON_LEN = 64

    /** `/audio/state` 一次最多同步几副耳机（正常一两副；防止异常列表把帧撑大）。 */
    const val STATE_MAX_ITEMS = 8

    private val MAC_REGEX = Regex("^([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}$")

    data class Req(val id: String, val mac: String, val name: String = "", val ts: Long = 0L)

    data class Ack(val id: String, val accept: Boolean, val reason: String = "")

    data class Go(val id: String)

    data class Result(val id: String, val ok: Boolean, val reason: String = "")

    // ---------------------------------------------------------------- 纯校验

    /** MAC 必须是 6 段两位十六进制；不接受空串、5 段、缺冒号。 */
    fun isValidMac(mac: String): Boolean = MAC_REGEX.matches(mac.trim())

    /** 统一成大写，避免大小写不同导致比对失败。 */
    fun normalizeMac(mac: String): String = mac.trim().uppercase()

    /** 设备名去空白并限长（对端传来的展示文本，不能无限长）。 */
    fun cleanName(name: String): String = name.trim().take(MAX_NAME_LEN)

    // ---------------------------------------------------------------- req

    fun encodeReq(req: Req): String = JsonFlat.encode(
        linkedMapOf(
            "id" to req.id.trim().take(MAX_ID_LEN),
            "mac" to normalizeMac(req.mac),
            "name" to cleanName(req.name),
            "ts" to req.ts,
        )
    )

    fun parseReq(json: String): Req? {
        if (json.isBlank()) return null
        val m = runCatching { JsonFlat.decode(json) }.getOrNull() ?: return null
        val id = (m["id"] as? String)?.trim().orEmpty()
        val mac = (m["mac"] as? String)?.trim().orEmpty()
        if (id.isEmpty() || id.length > MAX_ID_LEN) return null
        if (!isValidMac(mac)) return null
        val name = cleanName((m["name"] as? String) ?: "")
        val ts = (m["ts"] as? Number)?.toLong() ?: 0L
        return Req(id = id, mac = normalizeMac(mac), name = name, ts = ts)
    }

    // ---------------------------------------------------------------- ack

    fun encodeAck(ack: Ack): String = JsonFlat.encode(
        linkedMapOf(
            "id" to ack.id.trim().take(MAX_ID_LEN),
            "accept" to ack.accept,
            "reason" to ack.reason.trim().take(MAX_REASON_LEN),
        )
    )

    fun parseAck(json: String): Ack? {
        if (json.isBlank()) return null
        val m = runCatching { JsonFlat.decode(json) }.getOrNull() ?: return null
        val id = (m["id"] as? String)?.trim().orEmpty()
        if (id.isEmpty() || id.length > MAX_ID_LEN) return null
        val accept = m["accept"] as? Boolean ?: return null
        val reason = (m["reason"] as? String)?.trim()?.take(MAX_REASON_LEN).orEmpty()
        return Ack(id = id, accept = accept, reason = reason)
    }

    // ---------------------------------------------------------------- go

    fun encodeGo(go: Go): String =
        JsonFlat.encode(linkedMapOf("id" to go.id.trim().take(MAX_ID_LEN)))

    fun parseGo(json: String): Go? {
        if (json.isBlank()) return null
        val m = runCatching { JsonFlat.decode(json) }.getOrNull() ?: return null
        val id = (m["id"] as? String)?.trim().orEmpty()
        if (id.isEmpty() || id.length > MAX_ID_LEN) return null
        return Go(id)
    }

    // ---------------------------------------------------------------- state（已连耳机列表同步）

    /**
     * `/audio/state` 的载荷：本机当前 A2DP 已连接的耳机列表。
     * [reply] = true 表示这是对上一帧 state 的应答（收到后不再回，避免两端无限互发）。
     */
    data class State(val items: List<Pair<String, String>>, val reply: Boolean = false)

    private const val ITEM_SEP = '\u0001'

    fun encodeState(items: List<Pair<String, String>>, reply: Boolean = false): String {
        val text = items.asSequence()
            .mapNotNull { pair ->
                val mac = pair.first.trim()
                if (!isValidMac(mac)) return@mapNotNull null
                val name = cleanName(pair.second).replace('\n', ' ').replace(ITEM_SEP, ' ')
                normalizeMac(mac) + ITEM_SEP + name
            }
            .distinctBy { it.substringBefore(ITEM_SEP) }
            .take(STATE_MAX_ITEMS)
            .joinToString("\n")
        return JsonFlat.encode(
            linkedMapOf(
                "items" to text,
                "reply" to reply,
                "ts" to System.currentTimeMillis(),
            )
        )
    }

    /** 畸形 / 缺 items / 非字符串一律返回 null；非法 MAC 项跳过（不整帧丢弃），空列表是合法输入。 */
    fun parseState(json: String): State? {
        if (json.isBlank()) return null
        val m = runCatching { JsonFlat.decode(json) }.getOrNull() ?: return null
        val raw = m["items"] as? String ?: return null
        val reply = m["reply"] as? Boolean ?: false
        if (raw.isEmpty()) return State(emptyList(), reply)
        val items = raw.split('\n').mapNotNull { line ->
            val idx = line.indexOf(ITEM_SEP)
            if (idx <= 0) return@mapNotNull null
            val mac = line.substring(0, idx).trim()
            if (!isValidMac(mac)) return@mapNotNull null
            val name = line.substring(idx + 1).trim().take(MAX_NAME_LEN).ifEmpty { "蓝牙耳机" }
            normalizeMac(mac) to name
        }.distinctBy { it.first }.take(STATE_MAX_ITEMS)
        return State(items, reply)
    }

    // ---------------------------------------------------------------- result

    fun encodeResult(result: Result): String = JsonFlat.encode(
        linkedMapOf(
            "id" to result.id.trim().take(MAX_ID_LEN),
            "ok" to result.ok,
            "reason" to result.reason.trim().take(MAX_REASON_LEN),
        )
    )

    fun parseResult(json: String): Result? {
        if (json.isBlank()) return null
        val m = runCatching { JsonFlat.decode(json) }.getOrNull() ?: return null
        val id = (m["id"] as? String)?.trim().orEmpty()
        if (id.isEmpty() || id.length > MAX_ID_LEN) return null
        val ok = m["ok"] as? Boolean ?: return null
        val reason = (m["reason"] as? String)?.trim()?.take(MAX_REASON_LEN).orEmpty()
        return Result(id = id, ok = ok, reason = reason)
    }
}
