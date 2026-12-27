package com.duallink.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 首次引导流程纯逻辑的边界用例（#27）。
 *
 * 重点钉四件事：
 * 1. 步骤顺序固定 6 步（含可选的「后台可见」），首步没有「上一步」、末步没有「下一步」；
 * 2. 每步的完成判据在「只给一半权限」「一台都没配对」「计数为负」等边界下不误判；
 * 3. 重入引导的起始步骤落在第一个未完成的权限/设置上，配对与「后台可见」不参与起点判定；
 * 4. 返回后自动前进只在通知使用权 / 后台可见这两步、点过跳转且条件满足时才发生。
 */
class OnboardingFlowTest {

    @Test
    fun 步骤顺序_固定为角色到电池六步() {
        assertEquals(
            listOf(
                OnboardingStep.ROLE,
                OnboardingStep.BLUETOOTH,
                OnboardingStep.PAIR,
                OnboardingStep.NOTIFICATION,
                OnboardingStep.OVERLAY,
                OnboardingStep.BATTERY,
            ),
            OnboardingFlow.steps,
        )
        assertEquals(6, OnboardingFlow.total())
    }

    @Test
    fun 首步与末步_前后导航边界() {
        assertNull(OnboardingFlow.previous(OnboardingStep.ROLE))
        assertNull(OnboardingFlow.next(OnboardingStep.BATTERY))
        assertEquals(OnboardingStep.BLUETOOTH, OnboardingFlow.next(OnboardingStep.ROLE))
        assertEquals(OnboardingStep.PAIR, OnboardingFlow.previous(OnboardingStep.NOTIFICATION))
        assertEquals(OnboardingStep.OVERLAY, OnboardingFlow.next(OnboardingStep.NOTIFICATION))
        assertEquals(OnboardingStep.NOTIFICATION, OnboardingFlow.previous(OnboardingStep.OVERLAY))
        assertEquals(OnboardingStep.BATTERY, OnboardingFlow.next(OnboardingStep.OVERLAY))
        assertEquals(OnboardingStep.OVERLAY, OnboardingFlow.previous(OnboardingStep.BATTERY))
        assertTrue(OnboardingFlow.isLast(OnboardingStep.BATTERY))
        assertFalse(OnboardingFlow.isLast(OnboardingStep.OVERLAY))
        assertFalse(OnboardingFlow.isLast(OnboardingStep.ROLE))
    }

    @Test
    fun 步号与进度_从1起且末步为满() {
        assertEquals(1, OnboardingFlow.stepNumber(OnboardingStep.ROLE))
        assertEquals(5, OnboardingFlow.stepNumber(OnboardingStep.OVERLAY))
        assertEquals(6, OnboardingFlow.stepNumber(OnboardingStep.BATTERY))
        assertEquals(1f / 6f, OnboardingFlow.progress(OnboardingStep.ROLE), 0.0001f)
        assertEquals(2f / 6f, OnboardingFlow.progress(OnboardingStep.BLUETOOTH), 0.0001f)
        assertEquals(1.0f, OnboardingFlow.progress(OnboardingStep.BATTERY), 0.0001f)
    }

    @Test
    fun 完成判据_默认空状态只有角色算完成() {
        val empty = OnboardingStatus()
        assertTrue(OnboardingFlow.isSatisfied(OnboardingStep.ROLE, empty))
        assertFalse(OnboardingFlow.isSatisfied(OnboardingStep.BLUETOOTH, empty))
        assertFalse(OnboardingFlow.isSatisfied(OnboardingStep.PAIR, empty))
        assertFalse(OnboardingFlow.isSatisfied(OnboardingStep.NOTIFICATION, empty))
        assertFalse(OnboardingFlow.isSatisfied(OnboardingStep.OVERLAY, empty))
        assertFalse(OnboardingFlow.isSatisfied(OnboardingStep.BATTERY, empty))
    }

    @Test
    fun 后台可见判据_仅看是否已授权() {
        assertTrue(
            OnboardingFlow.isSatisfied(
                OnboardingStep.OVERLAY,
                OnboardingStatus(overlayGranted = true),
            )
        )
        assertFalse(
            OnboardingFlow.isSatisfied(
                OnboardingStep.OVERLAY,
                OnboardingStatus(notifAccess = true, postNotifOk = true, batteryIgnored = true),
            )
        )
    }

    @Test
    fun 配对判据_有已配对设备或已连接任一成立() {
        assertTrue(OnboardingFlow.isSatisfied(OnboardingStep.PAIR, OnboardingStatus(pairedCount = 1)))
        // 边界：计数为负属脏数据，不能当成已配对
        assertFalse(OnboardingFlow.isSatisfied(OnboardingStep.PAIR, OnboardingStatus(pairedCount = -1)))
        // 边界：已连接但列表暂时为空（系统查询抖动）仍算完成
        assertTrue(OnboardingFlow.isSatisfied(OnboardingStep.PAIR, OnboardingStatus(connected = true)))
    }

    @Test
    fun 通知判据_两样权限都满足才算完成() {
        assertFalse(
            OnboardingFlow.isSatisfied(
                OnboardingStep.NOTIFICATION,
                OnboardingStatus(notifAccess = true, postNotifOk = false),
            )
        )
        assertFalse(
            OnboardingFlow.isSatisfied(
                OnboardingStep.NOTIFICATION,
                OnboardingStatus(notifAccess = false, postNotifOk = true),
            )
        )
        assertTrue(
            OnboardingFlow.isSatisfied(
                OnboardingStep.NOTIFICATION,
                OnboardingStatus(notifAccess = true, postNotifOk = true),
            )
        )
    }

    @Test
    fun 电池判据_仅看是否已豁免() {
        assertTrue(OnboardingFlow.isSatisfied(OnboardingStep.BATTERY, OnboardingStatus(batteryIgnored = true)))
        assertFalse(OnboardingFlow.isSatisfied(OnboardingStep.BATTERY, OnboardingStatus(notifAccess = true)))
    }

    @Test
    fun 起始步骤_首次启动永远从角色开始() {
        val allDone = OnboardingStatus(
            btGranted = true,
            pairedCount = 3,
            connected = true,
            notifAccess = true,
            postNotifOk = true,
            batteryIgnored = true,
        )
        assertEquals(OnboardingStep.ROLE, OnboardingFlow.initialStep(firstRun = true, status = allDone))
        assertEquals(OnboardingStep.ROLE, OnboardingFlow.initialStep(firstRun = true, status = OnboardingStatus()))
    }

    @Test
    fun 起始步骤_重入时落在第一个未完成的权限步骤() {
        // 蓝牙权限没给：哪怕通知也没给，也先从蓝牙开始
        assertEquals(
            OnboardingStep.BLUETOOTH,
            OnboardingFlow.initialStep(
                firstRun = false,
                status = OnboardingStatus(btGranted = false, notifAccess = false),
            ),
        )
        // 蓝牙已给、通知使用权未给
        assertEquals(
            OnboardingStep.NOTIFICATION,
            OnboardingFlow.initialStep(
                firstRun = false,
                status = OnboardingStatus(btGranted = true, notifAccess = false, postNotifOk = true),
            ),
        )
        // 蓝牙已给、通知使用权已给但通知发送权限没给：仍落在通知步骤
        assertEquals(
            OnboardingStep.NOTIFICATION,
            OnboardingFlow.initialStep(
                firstRun = false,
                status = OnboardingStatus(btGranted = true, notifAccess = true, postNotifOk = false),
            ),
        )
        // 权限都齐了、电池优化没豁免
        assertEquals(
            OnboardingStep.BATTERY,
            OnboardingFlow.initialStep(
                firstRun = false,
                status = OnboardingStatus(
                    btGranted = true,
                    notifAccess = true,
                    postNotifOk = true,
                    batteryIgnored = false,
                ),
            ),
        )
        // 全部满足：回到第一步，不越界
        assertEquals(
            OnboardingStep.ROLE,
            OnboardingFlow.initialStep(
                firstRun = false,
                status = OnboardingStatus(
                    btGranted = true,
                    notifAccess = true,
                    postNotifOk = true,
                    batteryIgnored = true,
                ),
            ),
        )
        // 配对是可选项：一台都没配对不影响重入起点
        assertEquals(
            OnboardingStep.NOTIFICATION,
            OnboardingFlow.initialStep(
                firstRun = false,
                status = OnboardingStatus(
                    btGranted = true,
                    pairedCount = 0,
                    notifAccess = false,
                ),
            ),
        )
    }

    @Test
    fun 返回自动前进_未点过跳转或条件未满足都不前进() {
        val bothOk = OnboardingStatus(notifAccess = true, postNotifOk = true)
        // 没点过跳转
        assertFalse(OnboardingFlow.shouldAutoAdvance(OnboardingStep.NOTIFICATION, false, bothOk))
        // 点过跳转但只给了一半
        assertFalse(
            OnboardingFlow.shouldAutoAdvance(
                OnboardingStep.NOTIFICATION,
                true,
                OnboardingStatus(notifAccess = true, postNotifOk = false),
            )
        )
        assertFalse(
            OnboardingFlow.shouldAutoAdvance(
                OnboardingStep.NOTIFICATION,
                true,
                OnboardingStatus(notifAccess = false, postNotifOk = true),
            )
        )
        // 点过跳转且两样都满足 → 前进
        assertTrue(OnboardingFlow.shouldAutoAdvance(OnboardingStep.NOTIFICATION, true, bothOk))
    }

    @Test
    fun 返回自动前进_后台可见步点过跳转且已授权才前进() {
        // 没点过跳转
        assertFalse(
            OnboardingFlow.shouldAutoAdvance(
                OnboardingStep.OVERLAY,
                pendingReturn = false,
                status = OnboardingStatus(overlayGranted = true),
            )
        )
        // 点过跳转但还没授权
        assertFalse(
            OnboardingFlow.shouldAutoAdvance(
                OnboardingStep.OVERLAY,
                pendingReturn = true,
                status = OnboardingStatus(overlayGranted = false),
            )
        )
        // 点过跳转且已授权 → 前进到电池步骤
        assertTrue(
            OnboardingFlow.shouldAutoAdvance(
                OnboardingStep.OVERLAY,
                pendingReturn = true,
                status = OnboardingStatus(overlayGranted = true),
            )
        )
        assertEquals(OnboardingStep.BATTERY, OnboardingFlow.next(OnboardingStep.OVERLAY))
    }

    @Test
    fun 起始步骤_后台可见可选_未授权不阻塞重入起点() {
        // 蓝牙/通知/电池都完成，仅「后台可见」未授权：不卡在 OVERLAY，回到第一步
        assertEquals(
            OnboardingStep.ROLE,
            OnboardingFlow.initialStep(
                firstRun = false,
                status = OnboardingStatus(
                    btGranted = true,
                    notifAccess = true,
                    postNotifOk = true,
                    overlayGranted = false,
                    batteryIgnored = true,
                ),
            ),
        )
    }

    @Test
    fun 返回自动前进_其他步骤一律不触发() {
        val allOk = OnboardingStatus(
            btGranted = true,
            pairedCount = 2,
            connected = true,
            notifAccess = true,
            postNotifOk = true,
            batteryIgnored = true,
        )
        listOf(
            OnboardingStep.ROLE,
            OnboardingStep.BLUETOOTH,
            OnboardingStep.PAIR,
            OnboardingStep.BATTERY,
        ).forEach { step ->
            assertFalse(
                "步骤 $step 不应自动前进",
                OnboardingFlow.shouldAutoAdvance(step, pendingReturn = true, status = allOk),
            )
        }
    }
}
