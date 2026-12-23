package com.duallink.app.module

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 对端确认的纯逻辑边界用例（2026-12-23）：
 * 1. 策略：只有找手机 / 防丢报警停用需要确认，只有防丢报警改设置需要确认；
 * 2. 请求编解码：正常往返、中文与特殊字符、缺字段 / 空串 / 畸形 JSON / 类型不对返回 null；
 * 3. 应答编解码：true / false 往返，approve 缺失或非布尔一律判非法。
 */
class GuardCodecTest {

    // ------------------------------------------------------------ 策略

    @Test
    fun 停用找手机与防丢报警需要确认_其他模块不需要() {
        assertTrue(GuardPolicy.requiresDisableConfirm("builtin_find"))
        assertTrue(GuardPolicy.requiresDisableConfirm("builtin_lost"))
        assertFalse(GuardPolicy.requiresDisableConfirm("builtin_battery"))
        assertFalse(GuardPolicy.requiresDisableConfirm("clip_sync"))
        assertFalse(GuardPolicy.requiresDisableConfirm(""))
    }

    @Test
    fun 只有防丢报警修改设置才需要确认() {
        assertTrue(GuardPolicy.requiresSettingConfirm("builtin_lost"))
        assertFalse(GuardPolicy.requiresSettingConfirm("builtin_find"))
        assertFalse(GuardPolicy.requiresSettingConfirm("builtin_battery"))
    }

    // ------------------------------------------------------------ 请求编解码

    @Test
    fun 请求编码后可原样解析_含中文与引号() {
        val req = GuardCodec.Request(
            id = "req-1",
            moduleId = GuardPolicy.MODULE_LOST,
            op = GuardPolicy.OP_SETTING,
            key = "lost_mode",
            value = "仅震动",
            ts = 123456789L,
        )
        val parsed = GuardCodec.parseRequest(GuardCodec.encodeRequest(req))
        assertEquals(req, parsed)
    }

    @Test
    fun 请求特殊字符转义往返不丢失() {
        val req = GuardCodec.Request(
            id = "id\"x\\y",
            moduleId = GuardPolicy.MODULE_FIND,
            op = GuardPolicy.OP_DISABLE,
            ts = 1L,
        )
        val parsed = GuardCodec.parseRequest(GuardCodec.encodeRequest(req))
        assertNotNull(parsed)
        assertEquals(req.id, parsed!!.id)
        assertEquals(req.moduleId, parsed.moduleId)
        assertEquals(req.op, parsed.op)
    }

    @Test
    fun 请求缺字段或空字段返回null() {
        assertNull(GuardCodec.parseRequest(""))
        assertNull(GuardCodec.parseRequest("   "))
        assertNull(GuardCodec.parseRequest("{bad json"))
        assertNull(GuardCodec.parseRequest("{}"))
        assertNull(GuardCodec.parseRequest("""{"id":"","module":"builtin_find","op":"disable"}"""))
        assertNull(GuardCodec.parseRequest("""{"id":"1","module":"","op":"disable"}"""))
        assertNull(GuardCodec.parseRequest("""{"id":"1","module":"builtin_find","op":""}"""))
    }

    @Test
    fun 请求字段类型不对返回null或按默认值兜底() {
        // id 不是字符串 → 视为缺失
        assertNull(GuardCodec.parseRequest("""{"id":123,"module":"builtin_find","op":"disable"}"""))
        // 可选字段非字符串时按空串，不影响 id/module/op 有效帧的解析
        val parsed = GuardCodec.parseRequest(
            """{"id":"1","module":"builtin_find","op":"disable","key":123,"value":false,"ts":"x"}"""
        )
        assertNotNull(parsed)
        assertEquals("", parsed!!.key)
        assertEquals("", parsed.value)
        assertEquals(0L, parsed.ts)
    }

    @Test
    fun 设置值展示_开关转中文_其它原样() {
        assertEquals("开启", GuardCodec.displayValue(ModuleSettingType.SWITCH, "true"))
        assertEquals("关闭", GuardCodec.displayValue(ModuleSettingType.SWITCH, " FALSE "))
        assertEquals("maybe", GuardCodec.displayValue(ModuleSettingType.SWITCH, "maybe"))
        assertEquals("仅震动", GuardCodec.displayValue(ModuleSettingType.CHOICE, "仅震动"))
        assertEquals("自定义文本", GuardCodec.displayValue(ModuleSettingType.TEXT, "自定义文本"))
    }

    // ------------------------------------------------------------ 应答编解码

    @Test
    fun 应答允许与拒绝都往返正确() {
        val allow = GuardCodec.parseResponse(GuardCodec.encodeResponse("id-1", true))
        assertEquals(GuardCodec.Response("id-1", true), allow)
        val deny = GuardCodec.parseResponse(GuardCodec.encodeResponse("id-1", false))
        assertEquals(GuardCodec.Response("id-1", false), deny)
    }

    @Test
    fun 应答非法输入返回null() {
        assertNull(GuardCodec.parseResponse(""))
        assertNull(GuardCodec.parseResponse("{not json"))
        assertNull(GuardCodec.parseResponse("{}"))
        assertNull(GuardCodec.parseResponse("""{"id":"","approve":true}"""))
        assertNull(GuardCodec.parseResponse("""{"id":"x"}"""))
        assertNull(GuardCodec.parseResponse("""{"id":"x","approve":"true"}"""))
        assertNull(GuardCodec.parseResponse("""{"id":"x","approve":1}"""))
    }
}
