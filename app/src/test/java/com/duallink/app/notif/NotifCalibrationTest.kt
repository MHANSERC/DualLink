package com.duallink.app.notif

import com.duallink.proto.NotifPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 会话头像校准纯逻辑边界用例：
 * 1. 内容差异判据覆盖头像 / 标题 / 正文 / 大文本，忽略 ts；
 * 2. 同 ts 且内容变化必须顺延 ts（否则对端去重丢弃），同内容不顺延；
 * 3. 新帧 ts 本身更大时保留原值，不倒退。
 */
class NotifCalibrationTest {

    private fun payload(
        title: String = "Frisk邓",
        text: String = "在吗",
        big: String = "",
        avatar: String = "AAAA",
        ts: Long = 100L,
    ) = NotifPayload(
        id = "0|com.tencent.mm|1|null|10086",
        pkg = "com.tencent.mm",
        app = "微信",
        title = title,
        text = text,
        big = big,
        ts = ts,
        avatar = avatar,
    )

    @Test
    fun 内容完全相同不判差异_即使ts不同() {
        assertFalse(NotifCalibration.contentDiffers(payload(), payload(ts = 999L)))
    }

    @Test
    fun 头像出现或变化判差异() {
        assertTrue(NotifCalibration.contentDiffers(payload(avatar = ""), payload(avatar = "BBBB")))
        assertTrue(NotifCalibration.contentDiffers(payload(avatar = "AAAA"), payload(avatar = "BBBB")))
    }

    @Test
    fun 标题或正文变化判差异() {
        assertTrue(NotifCalibration.contentDiffers(payload(title = "张三"), payload(title = "李四")))
        assertTrue(NotifCalibration.contentDiffers(payload(text = "在吗"), payload(text = "在的")))
        assertTrue(NotifCalibration.contentDiffers(payload(big = "a"), payload(big = "a\nb")))
    }

    @Test
    fun 同ts且内容变化必须顺延ts() {
        val prev = payload(avatar = "AAAA", ts = 100L)
        val fresh = payload(avatar = "BBBB", ts = 100L)
        assertTrue(NotifCalibration.shouldBumpTs(prev, fresh))
        assertEquals(101L, NotifCalibration.bumpedTs(prev, fresh))
    }

    @Test
    fun ts倒退也顺延ts() {
        val prev = payload(avatar = "AAAA", ts = 100L)
        val fresh = payload(avatar = "BBBB", ts = 90L)
        assertTrue(NotifCalibration.shouldBumpTs(prev, fresh))
        assertEquals(101L, NotifCalibration.bumpedTs(prev, fresh))
    }

    @Test
    fun 同ts同内容不视为更新() {
        val prev = payload(ts = 100L)
        val fresh = payload(ts = 100L)
        assertFalse(NotifCalibration.shouldBumpTs(prev, fresh))
    }

    @Test
    fun 新帧ts更大时保持原ts不倒退() {
        val prev = payload(avatar = "AAAA", ts = 100L)
        val fresh = payload(avatar = "BBBB", ts = 120L)
        assertFalse(NotifCalibration.shouldBumpTs(prev, fresh))
        assertEquals(120L, NotifCalibration.bumpedTs(prev, fresh))
    }

    @Test
    fun 延迟复查仅内容不同才需补发() {
        val last = payload(avatar = "AAAA", ts = 100L)
        assertFalse(NotifCalibration.needsCorrection(last, payload(avatar = "AAAA", ts = 100L)))
        assertTrue(NotifCalibration.needsCorrection(last, payload(avatar = "BBBB", ts = 100L)))
        assertTrue(NotifCalibration.needsCorrection(last, payload(avatar = "AAAA", text = "新消息", ts = 100L)))
    }
}
