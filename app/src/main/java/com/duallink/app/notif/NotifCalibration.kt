package com.duallink.app.notif

import com.duallink.proto.NotifPayload

/**
 * 会话头像校准的纯逻辑。
 *
 * 背景：微信等应用更新通知时偶发「标题/正文已经是新消息、大图标还是上一条消息的头像」，
 * 或者两次更新复用同一个 postTime；后者会被接收端按 `pkg|id|ts` 去重键当成重复帧丢掉，
 * 结果通知卡上一直显示旧头像。这里把判据收成纯函数，便于单测与联网复核。
 */
object NotifCalibration {

    /** 通知到达后延迟复查活跃通知的时间：给应用把大图标/正文补齐留出窗口。 */
    const val DELAY_MS = 350L

    /** 同一通知 key 最多保留多少个快照（按最近使用淘汰，防长跑内存堆积）。 */
    const val MAX_TRACKED = 16

    /** 两次载荷的内容是否有差异（排除 ts：ts 只作去重键与时间戳，不算内容）。 */
    fun contentDiffers(a: NotifPayload, b: NotifPayload): Boolean =
        a.avatar != b.avatar || a.appIcon != b.appIcon || a.app != b.app ||
            a.title != b.title || a.text != b.text || a.big != b.big

    /**
     * 同一通知 key 的新帧若 ts 没变但内容变了，对端会按 `pkg|id|ts` 当成重复帧丢掉，
     * 必须顺延 ts 才能让对端受理这次更新。
     */
    fun shouldBumpTs(prev: NotifPayload, fresh: NotifPayload): Boolean =
        fresh.ts <= prev.ts && contentDiffers(prev, fresh)

    /** 修正帧时间戳：保证比上一帧大（对端去重键变化）；原 ts 本身就更新时保留原值。 */
    fun bumpedTs(prev: NotifPayload, fresh: NotifPayload): Long =
        if (fresh.ts > prev.ts) fresh.ts else prev.ts + 1

    /** 延迟复查时，当前活跃通知与已发快照内容不同才需要补发修正帧。 */
    fun needsCorrection(lastSent: NotifPayload, active: NotifPayload): Boolean =
        contentDiffers(lastSent, active)
}
