package com.duallink.app.notif

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 会话头像纯逻辑边界用例：
 * 1. 只有聊天软件包名才带头像（非聊天软件/空包名不带头像角标）；
 * 2. Base64 长度上限边界（等于上限放行，超 1 字符拒绝）。
 */
class NotifAvatarTest {

    @Test
    fun 聊天软件包名判定_QQ微信短信为真() {
        assertTrue(NotifAvatar.isChatPkg("com.tencent.mobileqq"))
        assertTrue(NotifAvatar.isChatPkg("com.tencent.mm"))
        assertTrue(NotifAvatar.isChatPkg("com.android.mms"))
    }

    @Test
    fun 非聊天软件与空包名判定为假() {
        assertFalse(NotifAvatar.isChatPkg("com.tencent.workbuddy.app"))
        assertFalse(NotifAvatar.isChatPkg("com.android.systemui"))
        assertFalse(NotifAvatar.isChatPkg(""))
        assertFalse(NotifAvatar.isChatPkg("COM.TENCENT.MM"))
    }

    @Test
    fun Base64长度上限边界() {
        assertTrue(NotifAvatar.withinLimit(""))
        assertTrue(NotifAvatar.withinLimit("A".repeat(NotifAvatar.MAX_B64_CHARS)))
        assertFalse(NotifAvatar.withinLimit("A".repeat(NotifAvatar.MAX_B64_CHARS + 1)))
    }

    @Test
    fun 上限值符合24KB原文字节约束() {
        // 24KB 原文 Base64 后约 32KB，40KB 的字符上限必须留得下 4/3 膨胀
        assertEquals(32 * 1024, (NotifAvatar.MAX_BYTES * 4 + 2) / 3)
        assertTrue(NotifAvatar.MAX_B64_CHARS > (NotifAvatar.MAX_BYTES * 4) / 3)
    }
}
