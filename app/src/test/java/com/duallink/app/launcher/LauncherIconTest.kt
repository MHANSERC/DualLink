package com.duallink.app.launcher

import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 桌面图标底色切换纯逻辑边界用例（2026-12-22）。
 *
 * 覆盖：
 * 1. 组件 enabledSetting 判定：DEFAULT 跟随 manifest 默认（深色开 / 白色关），
 *    ENABLED 为开，DISABLED / DISABLED_USER / DISABLED_UNTIL_USED 都算关；
 * 2. 两个 alias 同时只开一个才得到明确底色，同开 / 同关视为异常返回 null。
 */
class LauncherIconTest {

    @Test
    fun DEFAULT状态跟随manifest默认值() {
        assertTrue(
            LauncherIcon.isComponentOn(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, defaultOn = true)
        )
        assertFalse(
            LauncherIcon.isComponentOn(PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, defaultOn = false)
        )
    }

    @Test
    fun ENABLED恒为开_DISABLED系列恒为关() {
        assertTrue(
            LauncherIcon.isComponentOn(PackageManager.COMPONENT_ENABLED_STATE_ENABLED, defaultOn = false)
        )
        assertFalse(
            LauncherIcon.isComponentOn(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, defaultOn = true)
        )
        assertFalse(
            LauncherIcon.isComponentOn(PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER, defaultOn = true)
        )
        assertFalse(
            LauncherIcon.isComponentOn(
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED,
                defaultOn = true,
            )
        )
    }

    @Test
    fun 只开白色alias得到白色底() {
        assertEquals(true, LauncherIcon.variantOf(darkOn = false, lightOn = true))
    }

    @Test
    fun 只开深色alias得到深色底() {
        assertEquals(false, LauncherIcon.variantOf(darkOn = true, lightOn = false))
    }

    @Test
    fun 两个alias同开或同关视为异常() {
        assertNull(LauncherIcon.variantOf(darkOn = true, lightOn = true))
        assertNull(LauncherIcon.variantOf(darkOn = false, lightOn = false))
    }
}
