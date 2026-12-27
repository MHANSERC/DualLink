package com.duallink.app.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 蓝牙耳机流转的纯逻辑用例（2026-12-27）。
 *
 * 覆盖三块不依赖真机 / 蓝牙服务的逻辑：
 * 1. [AudioHandoverCodec]：MAC 合法性（大小写 / 段数 / 空白）、四条消息的编解码往返、
 *    畸形 / 缺字段 / 类型不对 / 超长输入一律返回 null 不抛异常；
 * 2. [AudioReason]：已知原因码翻译、未知码与空串不吞值；
 * 3. [AudioGuardPolicy]：回连顶回的窗口 / 次数 / 状态边界。
 */
class AudioHandoverCodecTest {

    // ------------------------------------------------------------ MAC 校验

    @Test
    fun `合法MAC大小写都接受并归一为大写`() {
        assertTrue(AudioHandoverCodec.isValidMac("25:02:13:AA:BB:CC"))
        assertTrue(AudioHandoverCodec.isValidMac(" 25:02:13:aa:bb:cc "))
        assertEquals("25:02:13:AA:BB:CC", AudioHandoverCodec.normalizeMac("25:02:13:aa:bb:cc"))
    }

    @Test
    fun `非法MAC被拒`() {
        assertFalse(AudioHandoverCodec.isValidMac(""))
        assertFalse(AudioHandoverCodec.isValidMac("   "))
        assertFalse(AudioHandoverCodec.isValidMac("25:02:13:AA:BB"))      // 少一段
        assertFalse(AudioHandoverCodec.isValidMac("25:02:13:AA:BB:CC:DD")) // 多一段
        assertFalse(AudioHandoverCodec.isValidMac("250213AABBCC"))         // 没有冒号
        assertFalse(AudioHandoverCodec.isValidMac("25:02:13:AA:BB:GG"))    // 非十六进制
        assertFalse(AudioHandoverCodec.isValidMac("2:02:13:AA:BB:CC"))     // 位数不足
    }

    // ------------------------------------------------------------ req

    @Test
    fun `req编解码往返`() {
        val req = AudioHandoverCodec.Req(id = "req-1", mac = "25:02:13:aa:bb:cc", name = "  FreeBuds 5  ", ts = 123L)
        val parsed = AudioHandoverCodec.parseReq(AudioHandoverCodec.encodeReq(req))
        assertEquals("req-1", parsed?.id)
        assertEquals("25:02:13:AA:BB:CC", parsed?.mac)
        assertEquals("FreeBuds 5", parsed?.name)
        assertEquals(123L, parsed?.ts)
    }

    @Test
    fun `req缺id或MAC非法时返回null`() {
        assertNull(AudioHandoverCodec.parseReq(""))
        assertNull(AudioHandoverCodec.parseReq("not json"))
        assertNull(AudioHandoverCodec.parseReq("{}"))
        assertNull(AudioHandoverCodec.parseReq("""{"id":"","mac":"25:02:13:AA:BB:CC"}"""))
        assertNull(AudioHandoverCodec.parseReq("""{"id":"a","mac":"bad"}"""))
        // 非字符串类型按缺失处理
        assertNull(AudioHandoverCodec.parseReq("""{"id":123,"mac":"25:02:13:AA:BB:CC"}"""))
        assertNull(AudioHandoverCodec.parseReq("""{"id":"a","mac":123}"""))
    }

    @Test
    fun `req缺name与ts时有默认值且name限长`() {
        val parsed = AudioHandoverCodec.parseReq("""{"id":"a","mac":"25:02:13:aa:bb:cc"}""")
        assertEquals("", parsed?.name)
        assertEquals(0L, parsed?.ts)
        val long = "x".repeat(200)
        val trimmed = AudioHandoverCodec.cleanName(long)
        assertEquals(AudioHandoverCodec.MAX_NAME_LEN, trimmed.length)
    }

    // ------------------------------------------------------------ ack

    @Test
    fun `ack编解码往返且accept必须为布尔`() {
        val ok = AudioHandoverCodec.parseAck(
            AudioHandoverCodec.encodeAck(AudioHandoverCodec.Ack("id-1", accept = false, reason = "denied"))
        )
        assertEquals("id-1", ok?.id)
        assertFalse(ok?.accept == true)
        assertEquals("denied", ok?.reason)
        assertNull(AudioHandoverCodec.parseAck("""{"id":"a","accept":"true"}"""))
        assertNull(AudioHandoverCodec.parseAck("""{"id":"a"}"""))
        assertNull(AudioHandoverCodec.parseAck("""{"accept":true}"""))
        assertNull(AudioHandoverCodec.parseAck(""))
    }

    // ------------------------------------------------------------ go

    @Test
    fun `go编解码往返与畸形输入`() {
        assertEquals("id-2", AudioHandoverCodec.parseGo(AudioHandoverCodec.encodeGo(AudioHandoverCodec.Go(" id-2 ")))?.id)
        assertNull(AudioHandoverCodec.parseGo(""))
        assertNull(AudioHandoverCodec.parseGo("""{"id":""}"""))
        assertNull(AudioHandoverCodec.parseGo("[]"))
    }

    // ------------------------------------------------------------ result

    @Test
    fun `result编解码往返且ok必须为布尔`() {
        val ok = AudioHandoverCodec.parseResult(
            AudioHandoverCodec.encodeResult(AudioHandoverCodec.Result("id-3", ok = true, reason = "ok"))
        )
        assertEquals("id-3", ok?.id)
        assertTrue(ok?.ok == true)
        assertEquals("ok", ok?.reason)
        val fail = AudioHandoverCodec.parseResult("""{"id":"id-4","ok":false}""")
        assertFalse(fail?.ok == true)
        assertEquals("", fail?.reason)
        assertNull(AudioHandoverCodec.parseResult("""{"id":"a","ok":"yes"}"""))
        assertNull(AudioHandoverCodec.parseResult("""{"ok":true}"""))
        assertNull(AudioHandoverCodec.parseResult(""))
    }

    // ------------------------------------------------------------ state（已连耳机列表同步）

    @Test
    fun `state编解码往返与reply标记`() {
        val encoded = AudioHandoverCodec.encodeState(
            listOf("25:02:13:aa:bb:cc" to "  MOONDROP PILL  ", "bad" to "x"),
            reply = true,
        )
        val parsed = AudioHandoverCodec.parseState(encoded)
        assertEquals(1, parsed?.items?.size)
        assertEquals("25:02:13:AA:BB:CC", parsed?.items?.get(0)?.first)
        assertEquals("MOONDROP PILL", parsed?.items?.get(0)?.second)
        assertTrue(parsed?.reply == true)
    }

    @Test
    fun `state空列表合法_畸形返回null_非法项跳过`() {
        val empty = AudioHandoverCodec.parseState(AudioHandoverCodec.encodeState(emptyList()))
        assertTrue(empty?.items?.isEmpty() == true)
        assertFalse(empty?.reply == true)
        assertNull(AudioHandoverCodec.parseState(""))
        assertNull(AudioHandoverCodec.parseState("{}"))                 // 缺 items
        assertNull(AudioHandoverCodec.parseState("""{"items":123}"""))  // 类型不对
        // 非法 MAC 行跳过，合法行保留
        val badJson = "{\"items\":\"badmac\u0001x\n25:02:13:AA:BB:CC\u0001good\"}"
        val bad = AudioHandoverCodec.parseState(badJson)
        assertEquals(1, bad?.items?.size)
        assertEquals("good", bad?.items?.get(0)?.second)
    }

    @Test
    fun `state超上限截断且名字里的分隔符被清理`() {
        val many = (0 until 12).map { i -> "25:02:13:00:00:%02X".format(i) to "耳机$i" }
        val parsed = AudioHandoverCodec.parseState(AudioHandoverCodec.encodeState(many))
        assertEquals(AudioHandoverCodec.STATE_MAX_ITEMS, parsed?.items?.size)
        // 名字里的换行与 \u0001 不能破坏编码结构
        val weird = AudioHandoverCodec.parseState(
            AudioHandoverCodec.encodeState(listOf("25:02:13:AA:BB:CC" to "A\nB\u0001C"))
        )
        assertEquals(1, weird?.items?.size)
        assertFalse(weird?.items?.get(0)?.second?.contains('\n') == true)
        assertFalse(weird?.items?.get(0)?.second?.contains('\u0001') == true)
    }

    // ------------------------------------------------------------ 原因文案

    @Test
    fun `已知原因码翻译为中文说明`() {
        assertEquals("成功", AudioReason.text(AudioReason.OK))
        assertEquals("对端用户拒绝", AudioReason.text(AudioReason.DENIED))
        assertTrue(AudioReason.text(AudioReason.PEER_DISABLED).contains("未开启"))
        assertTrue(AudioReason.text(AudioReason.NOT_PAIRED).contains("没有配对"))
        assertTrue(AudioReason.text(AudioReason.NOT_CONNECTED).contains("没有连着"))
        assertTrue(AudioReason.text(AudioReason.CONFIRM_TIMEOUT).contains("超时"))
    }

    @Test
    fun `未知与空原因码不吞值`() {
        assertEquals("自定义原因", AudioReason.text("自定义原因"))
        assertEquals("未知原因", AudioReason.text(""))
    }

    // ------------------------------------------------------------ 回连守护策略

    @Test
    fun `窗口内且未超次数时回连才顶回`() {
        // a2dp=CONNECTED(2) → 顶回
        assertTrue(AudioGuardPolicy.shouldIntercept(2, 0, attempts = 0, elapsedMs = 1000L))
        // a2dp=CONNECTING(1) → 顶回
        assertTrue(AudioGuardPolicy.shouldIntercept(1, 0, attempts = 0, elapsedMs = 1000L))
        // 仅 HFP 在连 → 也顶回
        assertTrue(AudioGuardPolicy.shouldIntercept(0, 2, attempts = 0, elapsedMs = 1000L))
        // 都断开 → 不顶
        assertFalse(AudioGuardPolicy.shouldIntercept(0, 0, attempts = 0, elapsedMs = 1000L))
        // 断开中 / 未知 → 不顶
        assertFalse(AudioGuardPolicy.shouldIntercept(3, 3, attempts = 0, elapsedMs = 1000L))
        assertFalse(AudioGuardPolicy.shouldIntercept(-1, -1, attempts = 0, elapsedMs = 1000L))
    }

    @Test
    fun `超窗口或达次数上限或时间回退不再顶回`() {
        assertFalse(
            AudioGuardPolicy.shouldIntercept(2, 0, attempts = 0, elapsedMs = AudioGuardPolicy.WINDOW_MS)
        )
        assertTrue(
            AudioGuardPolicy.shouldIntercept(2, 0, attempts = 0, elapsedMs = AudioGuardPolicy.WINDOW_MS - 1)
        )
        assertFalse(
            AudioGuardPolicy.shouldIntercept(2, 0, attempts = AudioGuardPolicy.MAX_ATTEMPTS, elapsedMs = 1000L)
        )
        assertTrue(
            AudioGuardPolicy.shouldIntercept(2, 0, attempts = AudioGuardPolicy.MAX_ATTEMPTS - 1, elapsedMs = 1000L)
        )
        // elapsed 为负（时钟回退 / 未发 GO）不顶
        assertFalse(AudioGuardPolicy.shouldIntercept(2, 0, attempts = 0, elapsedMs = -1L))
    }

    @Test
    fun `停止顶回原因只在越界时给出`() {
        assertNull(AudioGuardPolicy.stopReason(attempts = 0, elapsedMs = 0L))
        assertTrue(AudioGuardPolicy.stopReason(AudioGuardPolicy.MAX_ATTEMPTS, 0L)!!.contains("次数"))
        assertTrue(AudioGuardPolicy.stopReason(0, AudioGuardPolicy.WINDOW_MS)!!.contains("窗口"))
    }
}
