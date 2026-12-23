package com.duallink.app.module

import com.duallink.proto.JsonFlat

/**
 * 敏感操作对端确认的纯逻辑（2026-12-23）：协议编解码 + 哪些操作需要确认。
 *
 * 背景：关闭「找手机」或关闭 / 修改「防丢报警」会削弱对端找回和防丢能力，
 * 因此不能在本机单方面生效，必须把请求发给对端、由对端用户确认后才允许修改。
 *
 * 不放 Android 依赖，便于单测覆盖畸形 JSON、缺字段、类型不对与策略边界。
 */
object GuardPolicy {

    /** 与内置模块 id 保持一致（const 字符串；不在常量里引用模块对象，避免测试期初始化 Android Handler）。 */
    const val MODULE_FIND = "builtin_find"
    const val MODULE_LOST = "builtin_lost"

    const val OP_DISABLE = "disable"
    const val OP_SETTING = "setting"

    /** 停用该模块是否需要对端确认：找手机、防丢报警需要，其余模块不需要。 */
    fun requiresDisableConfirm(moduleId: String): Boolean =
        moduleId == MODULE_FIND || moduleId == MODULE_LOST

    /** 修改该模块设置是否需要对端确认：仅防丢报警需要。 */
    fun requiresSettingConfirm(moduleId: String): Boolean =
        moduleId == MODULE_LOST
}

/** 对端确认帧的扁平 JSON 编解码（不抛异常，畸形输入一律返回 null）。 */
object GuardCodec {

    data class Request(
        val id: String,
        val moduleId: String,
        val op: String,
        val key: String = "",
        val value: String = "",
        val ts: Long = 0L,
    )

    data class Response(val id: String, val approve: Boolean)

    fun encodeRequest(req: Request): String = JsonFlat.encode(
        linkedMapOf(
            "id" to req.id,
            "module" to req.moduleId,
            "op" to req.op,
            "key" to req.key,
            "value" to req.value,
            "ts" to req.ts,
        )
    )

    fun parseRequest(json: String): Request? {
        if (json.isBlank()) return null
        val m = runCatching { JsonFlat.decode(json) }.getOrNull() ?: return null
        val id = (m["id"] as? String)?.trim().orEmpty()
        val moduleId = (m["module"] as? String)?.trim().orEmpty()
        val op = (m["op"] as? String)?.trim().orEmpty()
        if (id.isEmpty() || moduleId.isEmpty() || op.isEmpty()) return null
        val key = (m["key"] as? String) ?: ""
        val value = (m["value"] as? String) ?: ""
        val ts = (m["ts"] as? Number)?.toLong() ?: 0L
        return Request(id = id, moduleId = moduleId, op = op, key = key, value = value, ts = ts)
    }

    fun encodeResponse(id: String, approve: Boolean): String =
        JsonFlat.encode(linkedMapOf("id" to id, "approve" to approve))

    fun parseResponse(json: String): Response? {
        if (json.isBlank()) return null
        val m = runCatching { JsonFlat.decode(json) }.getOrNull() ?: return null
        val id = (m["id"] as? String)?.trim().orEmpty()
        if (id.isEmpty()) return null
        val approve = m["approve"] as? Boolean ?: return null
        return Response(id, approve)
    }

    /** 把设置原始值翻成用户看得懂的文字（SWITCH 的 true/false → 开启/关闭，其它原样）。 */
    fun displayValue(type: ModuleSettingType, raw: String): String = when (type) {
        ModuleSettingType.SWITCH -> when (raw.trim().lowercase()) {
            "true" -> "开启"
            "false" -> "关闭"
            else -> raw
        }
        else -> raw
    }
}
