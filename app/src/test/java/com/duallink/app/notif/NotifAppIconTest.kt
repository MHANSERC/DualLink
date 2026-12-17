package com.duallink.app.notif

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 来源 App 图标载荷的纯逻辑边界：Base64 长度上限（等于上限放行、超 1 字符拒绝）。
 */
class NotifAppIconTest {

    @Test
    fun Base64长度上限边界() {
        assertTrue(NotifAppIcon.withinLimit(""))
        assertTrue(NotifAppIcon.withinLimit("A".repeat(NotifAppIcon.MAX_B64_CHARS)))
        assertFalse(NotifAppIcon.withinLimit("A".repeat(NotifAppIcon.MAX_B64_CHARS + 1)))
    }

    @Test
    fun 上限值留得下24KB原文的Base64膨胀() {
        assertTrue(NotifAppIcon.MAX_B64_CHARS > (NotifAppIcon.MAX_BYTES * 4) / 3)
    }
}
