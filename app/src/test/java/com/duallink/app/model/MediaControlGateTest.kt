package com.duallink.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 音乐控制权限闸的纯逻辑测试。
 *
 * 对应「不允许控制对端音乐时，本地还锁在播放状态」修复：UI 禁用、状态展示、本地媒体镜像
 * 三处必须共用 [mediaControlBlock] / [canControlPeerMedia] 这一套判据。
 */
class MediaControlGateTest {

    @Test
    fun `主力机方向允许且两端开关都开时放行`() {
        val block = mediaControlBlock(
            role = Role.PRIMARY,
            enabled = true,
            primaryControlsSecondary = true,
            secondaryControlsPrimary = false,
            peerEnabled = true,
        )
        assertEquals(MediaControlBlock.ALLOWED, block)
        assertTrue(canControlPeerMedia(Role.PRIMARY, true, true, false, true))
    }

    @Test
    fun `备用机方向允许且两端开关都开时放行`() {
        val block = mediaControlBlock(
            role = Role.SECONDARY,
            enabled = true,
            primaryControlsSecondary = false,
            secondaryControlsPrimary = true,
            peerEnabled = true,
        )
        assertEquals(MediaControlBlock.ALLOWED, block)
        assertTrue(canControlPeerMedia(Role.SECONDARY, true, false, true, true))
    }

    @Test
    fun `本机总开关关闭时优先级最高`() {
        val block = mediaControlBlock(
            role = Role.PRIMARY,
            enabled = false,
            primaryControlsSecondary = true,
            secondaryControlsPrimary = true,
            peerEnabled = false,
        )
        assertEquals(MediaControlBlock.LOCAL_DISABLED, block)
        assertFalse(canControlPeerMedia(Role.PRIMARY, false, true, true, false))
    }

    @Test
    fun `方向不允许时即使对端开关也关着仍先报方向`() {
        val primaryDenied = mediaControlBlock(
            role = Role.PRIMARY,
            enabled = true,
            primaryControlsSecondary = false,
            secondaryControlsPrimary = true,
            peerEnabled = false,
        )
        assertEquals(MediaControlBlock.DIRECTION_DENIED, primaryDenied)

        val secondaryDenied = mediaControlBlock(
            role = Role.SECONDARY,
            enabled = true,
            primaryControlsSecondary = true,
            secondaryControlsPrimary = false,
            peerEnabled = false,
        )
        assertEquals(MediaControlBlock.DIRECTION_DENIED, secondaryDenied)
    }

    @Test
    fun `方向允许但对端关闭音乐控制时拦截`() {
        val block = mediaControlBlock(
            role = Role.SECONDARY,
            enabled = true,
            primaryControlsSecondary = true,
            secondaryControlsPrimary = true,
            peerEnabled = false,
        )
        assertEquals(MediaControlBlock.PEER_DISABLED, block)
        assertFalse(canControlPeerMedia(Role.SECONDARY, true, true, true, false))
    }

    @Test
    fun `两个方向都关闭的自定义配置不允许任何角色控制`() {
        for (role in Role.entries) {
            val block = mediaControlBlock(
                role = role,
                enabled = true,
                primaryControlsSecondary = false,
                secondaryControlsPrimary = false,
                peerEnabled = true,
            )
            assertEquals(MediaControlBlock.DIRECTION_DENIED, block)
        }
    }

    @Test
    fun `穷举十六种布尔组合时放行结论始终等价于 block 为 ALLOWED`() {
        var allowedCount = 0
        for (role in Role.entries) {
            for (enabled in listOf(false, true)) {
                for (p2s in listOf(false, true)) {
                    for (s2p in listOf(false, true)) {
                        for (peerEnabled in listOf(false, true)) {
                            val block = mediaControlBlock(role, enabled, p2s, s2p, peerEnabled)
                            val can = canControlPeerMedia(role, enabled, p2s, s2p, peerEnabled)
                            assertEquals(block == MediaControlBlock.ALLOWED, can)
                            if (can) {
                                allowedCount++
                                assertTrue(enabled && peerEnabled)
                            }
                        }
                    }
                }
            }
        }
        // 每个角色：本机开关/对端开关必须都开，自己那一个方向必须开，另一个方向可开可不开
        // → 主力 2 种 + 备用 2 种 = 4
        assertEquals(4, allowedCount)
    }
}
