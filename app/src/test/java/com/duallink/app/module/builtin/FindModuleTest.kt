package com.duallink.app.module.builtin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 找手机（#18）纯逻辑边界：响铃时长档位解析与默认值一致性。
 */
class FindModuleTest {

    @Test
    fun 合法档位按秒解析() {
        assertEquals(30, FindModule.parseDurationSeconds("30秒"))
        assertEquals(60, FindModule.parseDurationSeconds("60秒"))
        assertEquals(120, FindModule.parseDurationSeconds("120秒"))
    }

    @Test
    fun 去空白与无单位数字也接受() {
        assertEquals(30, FindModule.parseDurationSeconds(" 30秒 "))
        assertEquals(45, FindModule.parseDurationSeconds("45"))
        assertEquals(5, FindModule.parseDurationSeconds("5秒"))
        assertEquals(300, FindModule.parseDurationSeconds("300秒"))
    }

    @Test
    fun 非法或越界值退回默认60秒() {
        val bad = listOf("", "  ", "abc", "秒", "0秒", "-5秒", "1秒", "4秒", "301秒", "999秒")
        bad.forEach { raw ->
            assertEquals("输入 [$raw] 应退回默认", 60, FindModule.parseDurationSeconds(raw))
        }
    }

    @Test
    fun 默认值必须落在档位选项里() {
        assertTrue(FindModule.DURATION_DEFAULT in FindModule.DURATION_OPTIONS)
        assertEquals(60, FindModule.parseDurationSeconds(FindModule.DURATION_DEFAULT))
        assertEquals(listOf(30, 60, 120), FindModule.DURATION_OPTIONS.map(FindModule::parseDurationSeconds))
    }

    @Test
    fun legacy路径认领了方案预留的find常量() {
        assertEquals("ring", FindModule.legacyPaths["/find/ring"])
        assertEquals("stop", FindModule.legacyPaths["/find/stop"])
        assertTrue(FindModule.frames().keys.containsAll(setOf("ring", "stop", "ping")))
    }
}
