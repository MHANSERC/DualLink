package com.duallink.app.clip

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 接收端处置决策的边界用例。
 *
 * 重点钉两件事：
 * 1. 凭据命中与时间戳过期在「自动写入」模式下必须仍然拒收（用户确认放开的是确认环节，不是这两条闸门）。
 * 2. 只有两道闸门都通过，才可能走到 [ClipPolicy.Write]；关掉自动写入则退回 [ClipPolicy.Stage]。
 */
class ClipPolicyTest {

    private val now = 1_700_000_000_000L
    private val ttl = 5 * 60_000L

    private fun decide(
        raw: String?,
        ts: Long = now,
        autoApply: Boolean = true,
        filterSensitive: Boolean = true,
        ttlMs: Long = ttl,
    ) = ClipPolicy.decide(raw, ts, now, autoApply, filterSensitive, ttlMs)

    @Test
    fun 自动写入_普通文本直接写入() {
        val d = decide("会议改到下午三点")
        assertTrue(d is ClipPolicy.Write)
        assertEquals("会议改到下午三点", (d as ClipPolicy.Write).text)
    }

    @Test
    fun 通知确认模式_通过校验则暂存并保留时间戳() {
        val d = decide("会议改到下午三点", autoApply = false)
        assertTrue(d is ClipPolicy.Stage)
        assertEquals("会议改到下午三点", (d as ClipPolicy.Stage).text)
        assertEquals(now, d.ts)
    }

    @Test
    fun 自动写入_凭据命中仍拒收() {
        // 形如一次性 API Key，命中 ClipGuard 的凭据规则
        val d = decide("sk-ant-api03-AbCdEf0123456789AbCdEf0123456789")
        assertTrue(d is ClipPolicy.Reject)
    }

    @Test
    fun 关闭凭据过滤后_凭据文本可写入() {
        val raw = "sk-ant-api03-AbCdEf0123456789AbCdEf0123456789"
        val d = decide(raw, filterSensitive = false)
        assertTrue(d is ClipPolicy.Write)
        assertEquals(raw, (d as ClipPolicy.Write).text)
    }

    @Test
    fun 自动写入_空内容仍拒收() {
        assertTrue(decide(null) is ClipPolicy.Reject)
        assertTrue(decide("") is ClipPolicy.Reject)
        assertTrue(decide("  \n ") is ClipPolicy.Reject)
    }

    @Test
    fun 关闭凭据过滤也不放过空内容() {
        assertTrue(decide(null, filterSensitive = false) is ClipPolicy.Reject)
        assertTrue(decide("", filterSensitive = false) is ClipPolicy.Reject)
    }

    @Test
    fun 自动写入_过期帧拒收且原因说明有效期() {
        val d = decide("旧内容", ts = now - ttl - 1)
        assertTrue(d is ClipPolicy.Reject)
        assertTrue((d as ClipPolicy.Reject).reason.contains("已过期"))
        assertTrue(d.reason.contains("5 分钟"))
    }

    @Test
    fun 恰好卡在有效期边界上仍可写入() {
        // isFresh 是闭区间：ts == now - ttl 不算过期，只有更旧才拒
        assertTrue(decide("边界内容", ts = now - ttl) is ClipPolicy.Write)
    }

    @Test
    fun 自动写入_来自未来的时间戳拒收() {
        assertTrue(decide("未来内容", ts = now + ClipGuard.FUTURE_SKEW_MS + 1) is ClipPolicy.Reject)
    }

    @Test
    fun 通知确认模式_过期帧同样拒收而不是暂存() {
        val d = decide("旧内容", ts = now - ttl - 1, autoApply = false)
        assertTrue(d is ClipPolicy.Reject)
    }

    @Test
    fun 超长内容两种模式都拒收() {
        val huge = "字".repeat(ClipGuard.MAX_CHARS + 1)
        assertTrue(decide(huge) is ClipPolicy.Reject)
        assertTrue(decide(huge, autoApply = false) is ClipPolicy.Reject)
    }
}
