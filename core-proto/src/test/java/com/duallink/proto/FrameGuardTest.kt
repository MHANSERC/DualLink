package com.duallink.proto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 发送侧序号 / nonce 与接收侧重放防护的单测（方案 §7.7.2）。
 * 全部纯 JVM，不依赖 Android。
 */
class FrameGuardTest {

    // ------------------------------------------------------- FrameSequence

    @Test
    fun `seq 从 1 开始单调递增`() {
        val s = FrameSequence()
        assertEquals(0, s.current())
        assertEquals(1, s.nextSeq())
        assertEquals(2, s.nextSeq())
        assertEquals(3, s.nextSeq())
        assertEquals(3, s.current())
    }

    @Test
    fun `nonce 每次生成都不同且不为 0`() {
        val s = FrameSequence()
        val nonces = HashSet<Long>()
        repeat(1000) {
            val n = s.nextNonce()
            assertNotEquals(0L, n)
            assertTrue("nonce 出现重复：$n", nonces.add(n))
        }
    }

    @Test
    fun `reset 后序号回到起点重新计数`() {
        val s = FrameSequence()
        s.nextSeq()
        s.nextSeq()
        s.reset()
        assertEquals(0, s.current())
        assertEquals(1, s.nextSeq())
    }

    // ---------------------------------------------------------- ReplayGuard

    @Test
    fun `序号递增且 nonce 未出现过则接受`() {
        val g = ReplayGuard()
        assertTrue(g.accept(1, 100L, 1_000L))
        assertTrue(g.accept(2, 200L, 1_000L))
        assertTrue(g.accept(3, 300L, 1_000L))
        assertEquals(3, g.lastSeq())
    }

    @Test
    fun `完全相同的 seq 与 nonce 二次到达被判定为重放`() {
        val g = ReplayGuard()
        assertTrue(g.accept(1, 100L, 1_000L))
        // 原样重放
        assertFalse(g.accept(1, 100L, 2_000L))
        // 换 nonce 但 seq 没前进，同样拒绝
        assertFalse(g.accept(1, 999L, 2_000L))
        assertEquals(1, g.lastSeq())
    }

    @Test
    fun `旧的 seq 即使 nonce 全新也被拒绝`() {
        val g = ReplayGuard()
        g.accept(5, 500L, 1_000L)
        assertFalse(g.accept(4, 444L, 1_000L))
        assertFalse(g.accept(0, 111L, 1_000L))
        // 同一 nonce 换个更大的 seq 依然算重复使用
        g.accept(6, 600L, 1_000L)
        assertFalse(g.accept(7, 600L, 1_000L))
        assertEquals(6, g.lastSeq())
    }
}
