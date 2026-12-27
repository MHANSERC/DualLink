package com.duallink.app.audio

/**
 * 蓝牙耳机流转的回连保护策略（纯逻辑，2026-12-27）。
 *
 * 背景（无 multipoint 耳机）：主力机断开耳机后，耳机可能按配对记忆自己回连主力机。
 * 普通 App 调不了 `BluetoothA2dp.setConnectionPolicy()`（需 BLUETOOTH_PRIVILEGED），
 * 所以主力机只能在流转窗口内监听该耳机的重连迹象，一旦出现就立刻再次断开顶回，
 * 直到备用机回执接管成功。
 *
 * 窗口与次数必须有上限——否则耳机反复重连会变成死循环与电量黑洞。
 * 实测（2026-12-27，HyperOS 4.0 / ColorOS 17）正常接管 1.2–2.5s 完成，窗口取 12s 足够；
 * 顶回间隔下限 500ms 防同一次重连被多条广播重复计数。
 */
object AudioGuardPolicy {

    /** 回连抑制窗口（从通知对端「开始连接」起算）。 */
    const val WINDOW_MS: Long = 12_000L

    /** 最多顶回次数：超过后放弃，交给超时回滚。 */
    const val MAX_ATTEMPTS: Int = 4

    /** 两次顶回的最小间隔，防止同一次重连的连续广播被重复计数。 */
    const val MIN_INTERVAL_MS: Long = 500L

    // 与 android.bluetooth.BluetoothProfile 常量一致；这里写字面量避免纯逻辑引用 Android 类
    private const val STATE_CONNECTED: Int = 2
    private const val STATE_CONNECTING: Int = 1

    private fun live(state: Int): Boolean = state == STATE_CONNECTING || state == STATE_CONNECTED

    /**
     * 此刻收到的状态变化是否应当被当成「耳机又连回本机了」而顶回。
     *
     * @param a2dpState 当前 A2DP 连接状态
     * @param hfpState  当前 HFP 连接状态
     * @param attempts  本轮已顶回次数
     * @param elapsedMs 距离发出 GO 的毫秒数
     */
    fun shouldIntercept(
        a2dpState: Int,
        hfpState: Int,
        attempts: Int,
        elapsedMs: Long,
    ): Boolean {
        if (attempts >= MAX_ATTEMPTS) return false
        if (elapsedMs < 0 || elapsedMs >= WINDOW_MS) return false
        return live(a2dpState) || live(hfpState)
    }

    /**
     * 是否已经超过窗口 / 次数上限（用于给日志解释「为什么不再顶回」）。
     * 未到上限返回 null。
     */
    fun stopReason(attempts: Int, elapsedMs: Long): String? = when {
        attempts >= MAX_ATTEMPTS -> "已达顶回次数上限（$MAX_ATTEMPTS 次）"
        elapsedMs >= WINDOW_MS -> "已超过回连抑制窗口（${WINDOW_MS / 1000}s）"
        else -> null
    }
}
