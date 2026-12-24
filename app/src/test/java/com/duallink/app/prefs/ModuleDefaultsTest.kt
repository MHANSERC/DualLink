package com.duallink.app.prefs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 模块默认开关的一次性迁移规则。
 *
 * 重点：全新安装默认停用（防丢报警），旧版升级不覆盖用户原来的选择。
 */
class ModuleDefaultsTest {

    private val lost = "builtin_lost"
    private val freshDefaults = setOf(lost)

    @Test
    fun 全新安装把默认停用模块写入停用集合() {
        val next = Prefs.resolveInitialDisabledModules(
            existingDisabled = emptySet(),
            hadExistingPrefs = false,
            freshInstallDisabled = freshDefaults,
        )
        assertTrue(next.contains(lost))
        assertEquals(1, next.size)
    }

    @Test
    fun 旧版升级保留用户原先启用状态不动() {
        // 老用户从没关过防丢报警（停用集合为空 = 之前默认启用），升级后仍保持启用
        val keptEnabled = Prefs.resolveInitialDisabledModules(
            existingDisabled = emptySet(),
            hadExistingPrefs = true,
            freshInstallDisabled = freshDefaults,
        )
        assertFalse(keptEnabled.contains(lost))

        // 老用户已显式停用其它模块：不追加、不删除任何项
        val existing = setOf("builtin_battery")
        val kept = Prefs.resolveInitialDisabledModules(
            existingDisabled = existing,
            hadExistingPrefs = true,
            freshInstallDisabled = freshDefaults,
        )
        assertEquals(existing, kept)
    }

    @Test
    fun 旧版升级中已停用的防丢报警保持不变() {
        val existing = setOf(lost, "builtin_art")
        val next = Prefs.resolveInitialDisabledModules(
            existingDisabled = existing,
            hadExistingPrefs = true,
            freshInstallDisabled = freshDefaults,
        )
        assertEquals(existing, next)
    }
}
