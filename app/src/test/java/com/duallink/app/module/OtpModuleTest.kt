package com.duallink.app.module

import com.duallink.app.module.builtin.OtpModule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「验证码复制」模块的设置声明与默认值回归。
 *
 * 用 `ctx = null` 读 `ModuleSettings`：按声明取默认值，不需要 Android 运行时也能锁住
 * 「自动复制默认开」「复制成功后撤掉通知默认开」这两条产品口径，避免以后被误改。
 */
class OtpModuleTest {

    @Test
    fun 模块标识与版本() {
        assertEquals("builtin_otp", OtpModule.id)
        assertEquals("验证码复制", OtpModule.name)
        assertEquals("1.0.0", OtpModule.version)
    }

    @Test
    fun 默认值_自动复制开_复制后撤通知开_敏感标记关() {
        assertTrue(OtpModule.autoCopyEnabled(null))
        assertTrue(OtpModule.dismissAfterCopyEnabled(null))
        // 默认不打敏感标记：与剪贴板同步一致，键盘上方候选条可见
        assertTrue(!OtpModule.sensitiveClipEnabled(null))
    }

    @Test
    fun 三项设置都已声明为开关() {
        val keys = OtpModule.settings.map { it.key }
        assertTrue(OtpModule.SETTING_AUTO_COPY in keys)
        assertTrue(OtpModule.SETTING_DISMISS_AFTER_COPY in keys)
        assertTrue(OtpModule.SETTING_SENSITIVE_CLIP in keys)
        assertEquals(3, OtpModule.settings.size)
        assertTrue(OtpModule.settings.all { it.type == ModuleSettingType.SWITCH })
        assertTrue(OtpModule.settings.all { it.title.isNotBlank() && it.summary.isNotBlank() })
    }

    @Test
    fun 说明页已填写摘要与分节() {
        val about = OtpModule.about
        assertTrue(about.summary.isNotBlank())
        assertTrue(about.sections.size >= 3)
        assertTrue(about.sections.all { it.title.isNotBlank() && it.lines.isNotEmpty() })
    }
}
