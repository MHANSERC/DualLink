package com.duallink.app.clip

/**
 * 收到 `/clip/text` 帧后的处置决策。
 *
 * 从 [ClipSync.onIncoming] 里抽出来的原因：原来「过滤 → 时效 → 挂通知」三段逻辑和
 * Context / NotificationManager 缠在一起，只能靠真机试。抽成纯函数后，凭据命中、
 * 过期、未来时间戳、自动写入、通知确认五种走向都能在 JVM 单测里钉死。
 *
 * 关键口径：自动写入（[Write]）与通知确认（[Stage]）分岔在最后一步，
 * 凭据过滤与时效校验在分岔之前，两条路径共用同一套闸门 —— 不存在「自动模式放松检查」。
 */
sealed interface ClipPolicy {

    /** 直接写进本机剪贴板（收到即写入模式）。 */
    data class Write(val text: String) : ClipPolicy

    /** 暂存并挂确认通知（通知确认模式）。 */
    data class Stage(val text: String, val ts: Long) : ClipPolicy

    /** 拒收：不写入、不暂存，只挂一条「未写入」提示。 */
    data class Reject(val reason: String) : ClipPolicy

    companion object {

        /**
         * 计算处置结果。
         *
         * @param raw 帧里的 text，可能缺失（null）
         * @param ts 帧里的时间戳；缺失时由调用方补当前时间
         * @param now 本机当前时间
         * @param autoApply 「收到对端剪贴板立即写入」是否开启
         * @param filterSensitive 是否拦截疑似凭据（关闭时只跳过凭据规则，空/超长仍拒收）
         * @param ttlMs 接收内容有效期
         */
        fun decide(
            raw: String?,
            ts: Long,
            now: Long,
            autoApply: Boolean,
            filterSensitive: Boolean,
            ttlMs: Long,
        ): ClipPolicy {
            val veto = ClipGuard.check(raw, filterSensitive)
            if (veto != null) return Reject(veto.reason)
            if (!ClipGuard.isFresh(ts, now, ttlMs)) {
                // 过期帧一律不写入：把旧内容写进去会盖掉用户此刻正用的剪贴板
                return Reject("已拒收：对端片段已过期（有效期 ${ttlMs / 60_000L} 分钟）")
            }
            val text = raw!!
            return if (autoApply) Write(text) else Stage(text, ts)
        }
    }
}
