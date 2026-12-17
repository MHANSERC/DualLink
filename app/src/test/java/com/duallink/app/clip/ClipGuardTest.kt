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

    // ---------------------------------------------------------------- A3：v1.1 新增规则

    @Test
    fun 六十四位十六进制私钥拒绝() {
        val hex = "4c0883a69102937d6231471b5dbb6204fe5129617082792ae468d01a3f362318"
        assertEquals(64, hex.length)
        assertNotNull(ClipGuard.check(hex))
        assertNotNull(ClipGuard.check("私钥 $hex"))                  // 带前缀照样拦
        assertNotNull(ClipGuard.check(hex.uppercase()))             // 大写形态
    }

    @Test
    fun 十六进制长度不匹配则放行() {
        // 纯小写且无数字混排，不会命中长令牌规则，只有 HEX64 可能命中
        assertNull(ClipGuard.check("a".repeat(63)))
        assertNull(ClipGuard.check("a".repeat(65)))
        // 65 位中嵌着 64 位也不行：前后必须不是 hex 字符
        assertNull(ClipGuard.check("a".repeat(320)))                // 5×64 连成一串，边界不成立
    }

    @Test
    fun evm地址拒绝() {
        assertNotNull(ClipGuard.check("0x52908400098527886E0F7030069857D2E4169EE7"))
        assertNotNull(ClipGuard.check("收款地址 0xde709f2102306220921060314715629080e2fb77 谢谢"))
        assertNull(ClipGuard.check("0x1234"))                       // 位数不够
        assertNull(ClipGuard.check("0x" + "a".repeat(39)))          // 39 位
    }

    @Test
    fun 十二词与二十四词助记词拒绝() {
        val m12 = "abandon ability able about above absent absorb abstract absurd abuse access accident"
        val m24 = "abandon ability able about above absent absorb abstract absurd abuse access accident " +
            "account accuse achieve acid acoustic acquire across act action actor actress actual"
        assertNotNull(ClipGuard.check(m12))
        assertNotNull(ClipGuard.check(m24))
        assertNotNull(ClipGuard.check("  $m12  "))                   // 首尾空白不影响
    }

    @Test
    fun 助记词形态的边界放行() {
        // 11 个词表词：数量不匹配
        assertNull(ClipGuard.check("abandon ability able about above absent absorb abstract absurd abuse access"))
        // 12 个词但含词表外的虚词："the" 不在 BIP-39 词表里
        assertNull(
            ClipGuard.check(
                "please review the document before you send it to me tomorrow morning"
            )
        )
        // 12 个词全在词表但数量是 13
        val m13 = "abandon ability able about above absent absorb abstract absurd abuse access accident account"
        assertNull(ClipGuard.check(m13))
    }

    @Test
    fun bearer令牌拒绝() {
        assertNotNull(ClipGuard.check("Bearer eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NSJ9.abc123"))
        assertNotNull(ClipGuard.check("Authorization: Bearer abc123def456"))
        assertNotNull(ClipGuard.check("bearer 9f8e7d6c5b4a3210"))   // 小写 + 短串含数字
    }

    @Test
    fun bearer普通英文句子放行() {
        // "authentication" 纯小写且不足 20 位、不含数字 → 不应被当作令牌
        assertNull(ClipGuard.check("please send the bearer authentication header"))
        // 后面没有令牌值
        assertNull(ClipGuard.check("Bearer 是一种认证方案"))
    }

    @Test
    fun 验证码短数字拒绝() {
        assertNotNull(ClipGuard.check("123456"))
        assertNotNull(ClipGuard.check("  4821  "))                   // 带空白，trim 后判定
        assertNotNull(ClipGuard.check("20261217"))                   // 8 位日期同形状，按用户决策一并拦
    }

    @Test
    fun 非纯数字或长度不符放行() {
        assertNull(ClipGuard.check("123"))                           // 3 位
        assertNull(ClipGuard.check("123456789"))                     // 9 位，超上限且不判卡号
        assertNull(ClipGuard.check("验证码 123456"))                  // 只拦整段纯数字
        assertNull(ClipGuard.check("42"))                            // 2 位
    }

    @Test
    fun 关闭凭据过滤后新规则一并放行() {
        assertNull(ClipGuard.check("123456", filterSensitive = false))
        assertNull(
            ClipGuard.check(
                "abandon ability able about above absent absorb abstract absurd abuse access accident",
                filterSensitive = false
            )
        )
        assertNull(ClipGuard.check("a".repeat(64), filterSensitive = false))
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

    @Test
    fun bip39词表完整() {
        assertTrue(Bip39Words.SET.size == Bip39Words.COUNT)
        assertTrue(Bip39Words.SET.contains("abandon"))
        assertTrue(Bip39Words.SET.contains("zoo"))
        // 虚词不应在词表内，否则普通英文句子容易误伤
        assertFalse(Bip39Words.SET.contains("the"))
    }
}
