package com.duallink.app.link

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 看门狗睡眠时长纯逻辑边界用例（2026-12-22 把固定 2s 轮询改为按到期时刻睡眠）。
 *
 * 覆盖：
 * 1. 空闲态：睡到 lastTxAt + HEARTBEAT_IDLE_MS；
 * 2. 有待回应 ping：睡到 pingSentAt + HEARTBEAT_TIMEOUT_MS（优先于空闲截止）；
 * 3. 已到期 / 时钟回退（deadline 已过）：返回下限 1ms，不返回 0 或负值；
 * 4. 参数为 0 的初值边界：不崩溃且给出合理等待。
 */
class LinkWatchdogScheduleTest {

    @Test
    fun 空闲刚发过数据_睡满整个空闲窗口() {
        assertEquals(
            LinkSession.HEARTBEAT_IDLE_MS,
            LinkSession.watchdogWaitMs(nowMs = 1_000L, pingSentAtMs = 0L, lastTxAtMs = 1_000L),
        )
    }

    @Test
    fun 空闲已过十秒_只睡剩余五秒() {
        assertEquals(
            5_000L,
            LinkSession.watchdogWaitMs(nowMs = 11_000L, pingSentAtMs = 0L, lastTxAtMs = 1_000L),
        )
    }

    @Test
    fun 空闲已超时_至少睡1毫秒不忙等() {
        assertEquals(
            1L,
            LinkSession.watchdogWaitMs(nowMs = 30_000L, pingSentAtMs = 0L, lastTxAtMs = 1_000L),
        )
    }

    @Test
    fun 有待回应ping_睡到心跳超时截止点() {
        assertEquals(
            LinkSession.HEARTBEAT_TIMEOUT_MS,
            LinkSession.watchdogWaitMs(nowMs = 2_000L, pingSentAtMs = 2_000L, lastTxAtMs = 2_000L),
        )
    }

    @Test
    fun 有待回应ping已过三秒_只睡剩余超时窗口() {
        assertEquals(
            5_000L,
            LinkSession.watchdogWaitMs(nowMs = 5_000L, pingSentAtMs = 2_000L, lastTxAtMs = 2_000L),
        )
    }

    @Test
    fun 有待回应ping已超时_至少睡1毫秒并优先于空闲窗口() {
        // 即使 lastTxAt 很早（空闲窗口也早已到期），ping 未决时也按超时截止点算
        assertEquals(
            1L,
            LinkSession.watchdogWaitMs(nowMs = 20_000L, pingSentAtMs = 2_000L, lastTxAtMs = 0L),
        )
    }

    @Test
    fun 时间初值全为零_不返回非正数() {
        assertEquals(
            LinkSession.HEARTBEAT_IDLE_MS,
            LinkSession.watchdogWaitMs(nowMs = 0L, pingSentAtMs = 0L, lastTxAtMs = 0L),
        )
    }
}
