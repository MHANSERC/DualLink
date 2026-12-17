package com.duallink.proto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.1 B1：会话 nonce 与会话密钥派生的边界用例。
 *
 * 钉住三件事：
 * 1. nonce 形态（32 位小写 hex）与生成随机性；
 * 2. 派生对称（两端算出同一把密钥）且长短 deviceId 拼接不产生歧义；
 * 3. 换 nonce 即换密钥 —— 旧会话的帧在新会话必然 HMAC 不匹配。
 */
class SessionNonceTest {

    @Test
    fun `生成的 nonce 合规且不重复`() {
        val seen = HashSet<String>()
        repeat(200) {
            val n = SessionNonce.generate()
            assertEquals(SessionNonce.HEX_LEN, n.length)
            assertTrue("应为小写 hex：$n", SessionNonce.isValid(n))
            assertTrue("出现重复 nonce：$n", seen.add(n))
        }
    }

    @Test
    fun `非法 nonce 一律拒绝`() {
        assertFalse(SessionNonce.isValid(null))
        assertFalse(SessionNonce.isValid(""))
        assertFalse(SessionNonce.isValid(" "))
        assertFalse(SessionNonce.isValid("a".repeat(SessionNonce.HEX_LEN - 1)))
        assertFalse(SessionNonce.isValid("a".repeat(SessionNonce.HEX_LEN + 1)))
        assertFalse(SessionNonce.isValid("A".repeat(SessionNonce.HEX_LEN)))      // 大写不认
        assertFalse(SessionNonce.isValid("g".repeat(SessionNonce.HEX_LEN)))      // 非 hex
        assertFalse(SessionNonce.isValid(" " + "a".repeat(SessionNonce.HEX_LEN))) // 前导空白
    }

    @Test
    fun `会话密钥对称且长度正确`() {
        val nA = SessionNonce.generate()
        val nB = SessionNonce.generate()
        val k1 = FrameHmac.deriveSessionKey("aaaa", nA, "bbbb", nB)
        val k2 = FrameHmac.deriveSessionKey("bbbb", nB, "aaaa", nA)
        assertEquals(FrameHmac.KEY_SIZE, k1.size)
        assertArrayEquals(k1, k2)
    }

    @Test
    fun `换会话 nonce 即换密钥`() {
        val n1 = SessionNonce.generate()
        val n2 = SessionNonce.generate()
        val n3 = SessionNonce.generate()
        val k1 = FrameHmac.deriveSessionKey("aaaa", n1, "bbbb", n2)
        // 对端 nonce 变了
        val kPeer = FrameHmac.deriveSessionKey("aaaa", n1, "bbbb", n3)
        // 本端 nonce 变了
        val kMine = FrameHmac.deriveSessionKey("aaaa", n3, "bbbb", n2)
        assertFalse(k1.contentEquals(kPeer))
        assertFalse(k1.contentEquals(kMine))
    }

    @Test
    fun `含 nonce 的新密钥与旧静态派生不同`() {
        val n = SessionNonce.generate()
        @Suppress("DEPRECATION")
        val old = FrameHmac.deriveKey("aaaa", "bbbb")
        val new = FrameHmac.deriveSessionKey("aaaa", n, "bbbb", n)
        assertEquals(FrameHmac.KEY_SIZE, old.size)
        assertFalse("新旧派生结果不得相同", old.contentEquals(new))
    }

    @Test
    fun `设备 ID 相同时按 nonce 排序仍对称`() {
        val n1 = SessionNonce.generate()
        val n2 = SessionNonce.generate()
        val k1 = FrameHmac.deriveSessionKey("same", n1, "same", n2)
        val k2 = FrameHmac.deriveSessionKey("same", n2, "same", n1)
        assertArrayEquals(k1, k2)
    }

    @Test
    fun `段间分隔符防止拼接歧义`() {
        // 没有分隔符时 ("ab","c") 与 ("a","bc") 会拼出同一个字节串
        val k1 = FrameHmac.deriveSessionKey("ab", "c", "x", "y")
        val k2 = FrameHmac.deriveSessionKey("a", "bc", "x", "y")
        assertNotEquals(k1.toList(), k2.toList())
    }
}
