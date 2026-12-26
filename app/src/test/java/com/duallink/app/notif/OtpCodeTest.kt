package com.duallink.app.notif

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 镜像通知验证码识别的边界用例。
 *
 * 重点钉三件事：
 * 1. 常见短信 / 银行 / 邮箱 / 登录通知的验证码能识别（中英文关键词、数字在关键词前后、4~8 位、前导 0 保留）；
 * 2. 群聊纯数字、手机号、日期时间、金额、脱敏号码、账号尾号等不能被当成验证码（宁可漏，不乱复制）；
 * 3. 多条候选时取离关键词最近的那条，且只在标题 + 最新正文范围内识别。
 */
class OtpCodeTest {

    @Test
    fun 中文短信_验证码为六位数字() {
        assertEquals(
            "123456",
            OtpCode.detect("", "【某银行】您的验证码为123456，5分钟内有效，请勿泄露给他人。"),
        )
    }

    @Test
    fun 短信雨课堂_全角冒号加前后文() {
        assertEquals(
            "322261",
            OtpCode.detect("北京慕华信息", "…雨课堂验证码是：322261，请不要透露给他人。如非本人操作，请忽略此短信。"),
        )
    }

    @Test
    fun QQ消息_带称呼前缀与全角逗号() {
        assertEquals(
            "123456",
            OtpCode.detect("note12turbo(2条新消息)", "该喝喝【XX】您的验证码为123456，5分钟内有效"),
        )
    }

    @Test
    fun 中文冒号紧贴_校验码四位() {
        assertEquals("4829", OtpCode.detect("", "【支付宝】校验码 4829，如非本人操作请忽略"))
    }

    @Test
    fun 前导零保留() {
        assertEquals("000123", OtpCode.detect("", "您的登录验证码是000123，10分钟内有效"))
    }

    @Test
    fun 英文验证码_关键词在前() {
        assertEquals("738492", OtpCode.detect("", "Your verification code is 738492 and expires in 10 minutes"))
    }

    @Test
    fun 英文验证码_数字在关键词前() {
        assertEquals("482913", OtpCode.detect("", "482913 is your one-time code. Do not share it."))
    }

    @Test
    fun 英文OTP缩写() {
        assertEquals("884213", OtpCode.detect("", "OTP: 884213"))
    }

    @Test
    fun 中文_数字在关键词前() {
        assertEquals("123456", OtpCode.detect("", "123456 是您的验证码"))
    }

    @Test
    fun 标题带关键词_正文给数字() {
        assertEquals("654321", OtpCode.detect("登录验证码", "您的动态码已发送：654321"))
    }

    @Test
    fun 动态码关键词_五位() {
        assertEquals("12345", OtpCode.detect("", "动态码 12345，仅供本次登录使用"))
    }

    @Test
    fun 八位验证码() {
        assertEquals("12345678", OtpCode.detect("", "验证码 12345678，请妥善保管"))
    }

    @Test
    fun 多条候选时取离关键词最近的() {
        assertEquals("123456", OtpCode.detect("", "验证码123456，订单号98765432"))
        assertEquals("123456", OtpCode.detect("", "订单号98765432，验证码123456"))
    }

    @Test
    fun 同距离时六位优先于四位() {
        // 两个候选与关键词的间隔相同（都是分隔符后紧贴），6 位更常见
        assertEquals("482913", OtpCode.detect("", "482913 验证码 2026"))
    }

    @Test
    fun 没有关键词的纯数字不算验证码() {
        assertNull(OtpCode.detect("", "今晚吃饭 666666"))
        assertNull(OtpCode.detect("", "123456"))
        assertNull(OtpCode.detect("群聊", "接龙 1 号"))
    }

    @Test
    fun 手机号不截取子串() {
        assertNull(OtpCode.detect("", "您的验证码已发送至13800138000，请注意查收"))
    }

    @Test
    fun 脱敏手机号不算验证码() {
        assertNull(OtpCode.detect("", "验证码已发送至138****5678，请注意查收"))
    }

    @Test
    fun 日期时间不算验证码() {
        assertNull(OtpCode.detect("", "验证码有效期至2026-12-26"))
        assertNull(OtpCode.detect("", "验证码将在12:30失效"))
    }

    @Test
    fun 金额不算验证码() {
        assertNull(OtpCode.detect("", "验证码金额1000元，请确认"))
    }

    @Test
    fun 账号尾号不算验证码() {
        assertNull(OtpCode.detect("", "验证码已发送，您尾号1234的卡今日消费100元"))
    }

    @Test
    fun 超长数字串不截取中间子串() {
        assertNull(OtpCode.detect("", "验证码 123456789"))
    }

    @Test
    fun 空输入与纯空白() {
        assertNull(OtpCode.detect("", ""))
        assertNull(OtpCode.detect("   ", "  \n "))
        assertNull(OtpCode.detect("验证码", ""))
    }
}
