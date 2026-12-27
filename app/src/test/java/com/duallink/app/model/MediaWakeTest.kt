package com.duallink.app.model

import com.duallink.proto.MediaWakeApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「唤醒对端音乐软件」纯逻辑策略测试（2026-12-27）。
 *
 * 覆盖：包名合法性（空值 / 边界长度 / 非法字符）、请求放行判定（未授权 / 非法包名 / 空列表 / 不在列表 / 放行）、
 * 对端列表清洗（非法包名 / 去重 / 截断 / 上限 / 控制字符）。
 */
class MediaWakeTest {

    // ------------------------------------------------------------ isValidWakePkg

    @Test
    fun `合法包名通过`() {
        assertTrue(isValidWakePkg("com.netease.cloudmusic"))
        assertTrue(isValidWakePkg("com.tencent.qqmusic"))
        assertTrue(isValidWakePkg("com.a1.b_2"))
        assertTrue(isValidWakePkg("  com.kugou.android  ")) // 首尾空白先 trim
        assertTrue(isValidWakePkg("a.b"))
    }

    @Test
    fun `空值与空白不是合法包名`() {
        assertFalse(isValidWakePkg(""))
        assertFalse(isValidWakePkg("   "))
    }

    @Test
    fun `单段与非法字符被拒`() {
        assertFalse(isValidWakePkg("netease")) // 没有点，不是安卓包名
        assertFalse(isValidWakePkg(".com.a"))
        assertFalse(isValidWakePkg("com..a"))
        assertFalse(isValidWakePkg("com.a."))
        assertFalse(isValidWakePkg("com.a b"))
        assertFalse(isValidWakePkg("com.a/b"))
        assertFalse(isValidWakePkg("com.a;rm -rf"))
        assertFalse(isValidWakePkg("1com.a")) // 首段必须字母开头
        assertFalse(isValidWakePkg("com.a\nb"))
    }

    @Test
    fun `超长包名被拒而边界长度通过`() {
        val prefix = "com."
        val ok = prefix + "a".repeat(MEDIA_WAKE_PKG_MAX - prefix.length)
        assertEquals(MEDIA_WAKE_PKG_MAX, ok.length)
        assertTrue(isValidWakePkg(ok))
        assertFalse(isValidWakePkg(ok + "a"))
    }

    // ------------------------------------------------------------ mediaWakeRejectReason

    @Test
    fun `未授权时最先拒绝`() {
        assertEquals(
            MediaWakeReject.NOT_AUTHORIZED,
            mediaWakeRejectReason("com.a.b", listOf("com.a.b"), peerAllowed = false)
        )
        // 未授权时不泄露列表是否存在：即使请求包名非法也先报未授权
        assertEquals(
            MediaWakeReject.NOT_AUTHORIZED,
            mediaWakeRejectReason("", emptyList(), peerAllowed = false)
        )
    }

    @Test
    fun `请求包名非法被拒`() {
        assertEquals(
            MediaWakeReject.BAD_PKG,
            mediaWakeRejectReason("", listOf("com.a.b"), peerAllowed = true)
        )
        assertEquals(
            MediaWakeReject.BAD_PKG,
            mediaWakeRejectReason("   ", listOf("com.a.b"), peerAllowed = true)
        )
        assertEquals(
            MediaWakeReject.BAD_PKG,
            mediaWakeRejectReason("not a pkg", listOf("com.a.b"), peerAllowed = true)
        )
    }

    @Test
    fun `本机列表为空被拒`() {
        assertEquals(
            MediaWakeReject.NO_TARGET,
            mediaWakeRejectReason("com.a.b", emptyList(), peerAllowed = true)
        )
        // 只有空白项也视为空列表
        assertEquals(
            MediaWakeReject.NO_TARGET,
            mediaWakeRejectReason("com.a.b", listOf("", "   "), peerAllowed = true)
        )
    }

    @Test
    fun `请求不在本机允许列表被拒`() {
        assertEquals(
            MediaWakeReject.NOT_IN_LIST,
            mediaWakeRejectReason(
                "com.tencent.qqmusic",
                listOf("com.netease.cloudmusic", "com.kugou.android"),
                peerAllowed = true
            )
        )
        // 大小写敏感：安卓包名区分大小写
        assertEquals(
            MediaWakeReject.NOT_IN_LIST,
            mediaWakeRejectReason("com.A.B", listOf("com.a.b"), peerAllowed = true)
        )
    }

    @Test
    fun `在列表里时放行且首尾空白不影响比对`() {
        val allowed = listOf("com.netease.cloudmusic", "com.tencent.qqmusic")
        assertNull(mediaWakeRejectReason("com.netease.cloudmusic", allowed, peerAllowed = true))
        assertNull(mediaWakeRejectReason("  com.tencent.qqmusic ", allowed, peerAllowed = true))
        assertNull(
            mediaWakeRejectReason("com.a.b", listOf("  com.a.b  "), peerAllowed = true)
        )
    }

    // ------------------------------------------------------------ sanitizeWakeApps

    @Test
    fun `清洗保留合法条目与原顺序`() {
        val input = listOf(
            MediaWakeApp("com.netease.cloudmusic", "网易云音乐"),
            MediaWakeApp("com.tencent.qqmusic", "QQ音乐"),
        )
        assertEquals(input, sanitizeWakeApps(input))
    }

    @Test
    fun `清洗丢弃非法包名与空条目`() {
        val input = listOf(
            MediaWakeApp("", "空包名"),
            MediaWakeApp("not a pkg", "非法"),
            MediaWakeApp("com.ok.app", "合法"),
            MediaWakeApp("  ", "空白"),
        )
        assertEquals(listOf(MediaWakeApp("com.ok.app", "合法")), sanitizeWakeApps(input))
    }

    @Test
    fun `清洗按包名去重保留先出现的`() {
        val input = listOf(
            MediaWakeApp("com.a.b", "第一次"),
            MediaWakeApp("com.a.b", "第二次"),
            MediaWakeApp(" com.a.b ", "第三次"),
        )
        assertEquals(listOf(MediaWakeApp("com.a.b", "第一次")), sanitizeWakeApps(input))
    }

    @Test
    fun `清洗截断到上限`() {
        val many = (1..20).map { MediaWakeApp("com.app$it", "App$it") }
        val out = sanitizeWakeApps(many)
        assertEquals(MEDIA_WAKE_MAX_APPS, out.size)
        assertEquals("com.app1", out.first().pkg)
        assertEquals("com.app$MEDIA_WAKE_MAX_APPS", out.last().pkg)
    }

    @Test
    fun `清洗去掉展示名控制字符并截断长度`() {
        val longName = "音".repeat(MEDIA_WAKE_APP_MAX + 30)
        val out = sanitizeWakeApps(
            listOf(
                MediaWakeApp("com.a.b", " 网\u0001易\n云 音乐 "),
                MediaWakeApp("com.c.d", longName),
            )
        )
        assertEquals("网易云 音乐", out[0].app)
        assertEquals(MEDIA_WAKE_APP_MAX, out[1].app.length)
    }

    @Test
    fun `清洗空输入返回空列表`() {
        assertTrue(sanitizeWakeApps(emptyList()).isEmpty())
    }
}
