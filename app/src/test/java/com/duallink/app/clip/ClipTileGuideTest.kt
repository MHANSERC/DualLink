package com.duallink.app.clip

import android.os.Build
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 剪贴板磁贴引导的结果码文案与版本判定。
 *
 * 重点防两类错：成功码被说成失败、失败码被说成成功（用户以为加上了、面板里却找不到）。
 */
class ClipTileGuideTest {

    @Test
    fun 已添加提示里说明去哪点() {
        val msg = ClipTileGuide.resultMessage(2)
        assertTrue(msg.contains("已添加"))
        assertTrue(msg.contains("同步剪贴板"))
    }

    @Test
    fun 已存在提示不重复添加() {
        val msg = ClipTileGuide.resultMessage(1)
        assertTrue(msg.contains("已经在"))
    }

    @Test
    fun 未添加提示引导手动步骤() {
        val msg = ClipTileGuide.resultMessage(0)
        assertTrue(msg.contains("手动"))
    }

    @Test
    fun 不在前台提示回页面重试() {
        val msg = ClipTileGuide.resultMessage(1004)
        assertTrue(msg.contains("页面"))
    }

    @Test
    fun 请求进行中提示稍等() {
        val msg = ClipTileGuide.resultMessage(1001)
        assertTrue(msg.contains("稍等"))
    }

    @Test
    fun 其余系统错误码都归为手动引导并带原始码() {
        for (code in listOf(1000, 1002, 1003, 1005)) {
            val msg = ClipTileGuide.resultMessage(code)
            assertTrue(msg.contains("手动"))
            assertTrue(msg.contains(code.toString()))
        }
    }

    @Test
    fun 未知结果码不误报成功() {
        val msg = ClipTileGuide.resultMessage(99)
        assertFalse(msg.contains("已添加"))
        assertTrue(msg.contains("手动"))
        assertTrue(msg.contains("99"))
    }

    @Test
    fun 一键添加入口只在安卓13及以上可用() {
        // JVM 单测里 Build.VERSION.SDK_INT 为 0，应判为不可用
        assertEquals(Build.VERSION.SDK_INT >= 33, ClipTileGuide.canOneTap())
        assertFalse(ClipTileGuide.canOneTap())
    }

    @Test
    fun 版本常量与提示文案非空() {
        assertTrue(ClipTileGuide.LABEL.isNotEmpty())
        assertFalse(ClipTileGuide.resultMessage(2).isBlank())
    }
}
