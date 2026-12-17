package com.duallink.app.clip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 敏感内容闸门的边界用例。
 *
 * 两类都不能错：
 * - 漏放（该拦没拦）：一次性验证密钥、卡号、长令牌上链路，K-14 直接不成立。
 * - 误拦（不该拦却拦）：用户复制一句正常话发不过去，功能等于废掉。
 */
class ClipGuardTest {

    @Test
    fun 普通中文放行() {
        assertNull(ClipGuard.check("明天上午十点开会，记得带上电脑和转接头"))
    }

    @Test
    fun 空值拒绝() {
        assertNotNull(ClipGuard.check(null))
        assertNotNull(ClipGuard.check(""))
        assertNotNull(ClipGuard.check("   \n\t "))
    }

    @Test
    fun 恰好到上限放行() {
        assertNull(ClipGuard.check("字".repeat(ClipGuard.MAX_CHARS)))
    }

    @Test
    fun 超上限拒绝() {
        assertNotNull(ClipGuard.check("字".repeat(ClipGuard.MAX_CHARS + 1)))
    }

    @Test
    fun 二次验证密钥拒绝() {
        assertNotNull(ClipGuard.check("otpauth://totp/DualLink?secret=JBSWY3DPEHPK3PXP&issuer=x"))
        assertNotNull(ClipGuard.check("otpauth-migration://offline?data=CjEKCkhlbGxv"))
    }

    @Test
    fun luhn通过的卡号拒绝() {
        // Visa 测试号，Luhn 有效
        assertNotNull(ClipGuard.check("4111111111111111"))
        assertNotNull(ClipGuard.check("卡号：4111 1111 1111 1111 有效期 12/28"))
    }

    @Test
    fun luhn不过的订单号放行() {
        assertNull(ClipGuard.check("202412150001234567"))
        assertNull(ClipGuard.check("订单 202412150001234567 已发货"))
    }

    @Test
    fun pem私钥拒绝() {
        assertNotNull(ClipGuard.check("-----BEGIN RSA PRIVATE KEY-----\nMIIEow..."))
    }

    @Test
    fun 长混排令牌拒绝() {
        assertNotNull(ClipGuard.check("eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.dozjgNryP4J3jVmNHl0w5N_XgL0n3I9PlFUP0THsR8U"))
        assertNotNull(ClipGuard.check("A1b2C3d4E5f6G7h8I9j0K1l2M3n4O5p6Q7r8S9t0"))
    }

    @Test
    fun 长英文段落放行() {
        val para = "The quick brown fox jumps over the lazy dog, " +
            "and then it keeps running across the field until sunset. " +
            "Please review the draft before Friday and send your comments."
        assertNull(ClipGuard.check(para))
    }

    @Test
    fun 普通网址放行() {
        assertNull(ClipGuard.check("https://example.com/docs/quick-start?tab=1"))
    }

    @Test
    fun 时间戳窗口边界() {
        val now = 1_700_000_000_000L
        assertNull(ClipGuard.check("正常文本"))                       // 前置：内容本身不拦
        assertTrue(ClipGuard.isFresh(now, now))                       // 刚刚发的
        assertTrue(ClipGuard.isFresh(now - ClipGuard.TTL_MS, now))    // 正好到 TTL 下界
        assertTrue(ClipGuard.isFresh(now + ClipGuard.FUTURE_SKEW_MS, now)) // 正好到超前上界
        assertFalse(ClipGuard.isFresh(now - ClipGuard.TTL_MS - 1, now))    // 过期 1ms
        assertFalse(ClipGuard.isFresh(now + ClipGuard.FUTURE_SKEW_MS + 1, now)) // 超前 1ms
        assertFalse(ClipGuard.isFresh(0L, now))                       // 缺 ts / 对端没填
        assertFalse(ClipGuard.isFresh(-1L, now))
    }

    @Test
    fun ttl上限收紧到六十分钟() {
        assertEquals(60 * 60_000L, ClipGuard.MAX_TTL_MS)
        val now = 1_700_000_000_000L
        // 允许的上限值正好是 60 分钟
        assertTrue(ClipGuard.isFresh(now - 60 * 60_000L, now, 60 * 60_000L))
        // 超过上限的 ttl 不被采纳，退回默认 5 分钟：6 分钟前的帧因此判过期
        assertFalse(ClipGuard.isFresh(now - 6 * 60_000L, now, 61 * 60_000L))
    }
}
