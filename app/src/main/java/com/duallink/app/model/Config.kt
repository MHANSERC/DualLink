package com.duallink.app.model

/** 业务角色（方案 §5.6）。与传输角色（Server/Client）无关。 */
enum class Role {
    PRIMARY,    // 主力机
    SECONDARY;  // 备用机

    val label: String
        get() = when (this) {
            PRIMARY -> "主力机"
            SECONDARY -> "备用机"
        }
}

/**
 * 通知同步方向预设（方案 §5.6.4 的 ② 层）。
 * 注意 CUSTOM：当用户在「双向」下单独关掉某个方向时自动落到这里。
 */
enum class MirrorPreset {
    PRIMARY_TO_SECONDARY,
    SECONDARY_TO_PRIMARY,
    BOTH,
    CUSTOM;

    val label: String
        get() = when (this) {
            PRIMARY_TO_SECONDARY -> "主力→备用"
            SECONDARY_TO_PRIMARY -> "备用→主力"
            BOTH -> "双向"
            CUSTOM -> "自定义"
        }
}

/**
 * 本机是否需要把通知发出去。
 *
 * 发送端决定「发不发」，接收端决定「显不显示」——
 * 两端规则必须一致，否则会出现「A 以为在镜像、B 静默丢弃」（方案 §5.6.4）。
 */
fun shouldSendNotification(
    role: Role,
    enabled: Boolean,
    primaryToSecondary: Boolean,
    secondaryToPrimary: Boolean,
): Boolean {
    if (!enabled) return false
    return when (role) {
        Role.PRIMARY -> primaryToSecondary
        Role.SECONDARY -> secondaryToPrimary
    }
}

/** 预设 → 两个单方向开关。用户切预设时用它同步 ③ 层状态。 */
fun MirrorPreset.toSwitches(): Pair<Boolean, Boolean> = when (this) {
    MirrorPreset.PRIMARY_TO_SECONDARY -> true to false
    MirrorPreset.SECONDARY_TO_PRIMARY -> false to true
    MirrorPreset.BOTH -> true to true
    MirrorPreset.CUSTOM -> true to false // 兜底，实际以存储值为准
}

/** 两个开关 → 预设（用户手动改开关时反推）。 */
fun switchesToPreset(p2s: Boolean, s2p: Boolean): MirrorPreset = when {
    p2s && s2p -> MirrorPreset.BOTH
    p2s -> MirrorPreset.PRIMARY_TO_SECONDARY
    s2p -> MirrorPreset.SECONDARY_TO_PRIMARY
    else -> MirrorPreset.CUSTOM
}

// ============================================================ 音乐播放控制（§5.8）
//
// 和通知镜像**完全独立**的另一套方向配置。注意这里的 p2s / s2p 语义和通知那套不同：
//
//   通知：p2s = 「主力机的通知流到备用机」
//   音乐：p2s = 「主力机被允许控制备用机的播放」
//
// 两者方向相反（一个是"推内容"，一个是"下命令"），所以**不能共用同一组布尔值**，
// 否则用户调通知方向时会顺手把音乐控制权改掉。

/**
 * 音乐控制方向预设（§5.8 的 ② 层）。
 *
 * 默认 [SECONDARY_CONTROLS_PRIMARY]：典型场景是主力机连着耳机放歌、
 * 备用机拿在手上当遥控器。和通知的默认方向正好相反，这是刻意的。
 */
enum class MediaPreset {
    PRIMARY_CONTROLS_SECONDARY,
    SECONDARY_CONTROLS_PRIMARY,
    BOTH,
    CUSTOM;

    val label: String
        get() = when (this) {
            PRIMARY_CONTROLS_SECONDARY -> "主力控备用"
            SECONDARY_CONTROLS_PRIMARY -> "备用控主力"
            BOTH -> "双向"
            CUSTOM -> "自定义"
        }
}

/**
 * 本机是否被允许去控制对端的播放。
 *
 * 决定：本机的播放/暂停/切歌按钮能不能点、点了发不发 `/media/cmd`。
 */
fun mayControlPeer(
    role: Role,
    enabled: Boolean,
    primaryControlsSecondary: Boolean,
    secondaryControlsPrimary: Boolean,
): Boolean {
    if (!enabled) return false
    return when (role) {
        Role.PRIMARY -> primaryControlsSecondary
        Role.SECONDARY -> secondaryControlsPrimary
    }
}

/**
 * 本机控制对端音乐被拦下的原因。
 *
 * 为什么要把「原因」单独建模：卡片禁用、状态展示、本地媒体镜像三处必须用同一套判据，
 * 否则会出现「按钮不让点，但界面还显示对端正在播放 / 本机媒体通知还挂在播放态」。
 */
enum class MediaControlBlock {
    /** 三闸全开：本机可以控制对端音乐。 */
    ALLOWED,

    /** 本机音乐控制总开关关闭。 */
    LOCAL_DISABLED,

    /** 本机总开关开了，但当前控制方向没给本机 → 对端的控制权。 */
    DIRECTION_DENIED,

    /** 方向允许，但对端音乐控制总开关关闭（对端会拒收指令，也不该再展示它的播放态）。 */
    PEER_DISABLED,
}

/**
 * 计算本机控制对端音乐的状态。
 *
 * 三个输入都是「当前有效配置」：本机开关、本机角色/方向；[peerEnabled] 是对端在握手或
 * `/media/dir` 里声明的总开关（对端己方意愿，不能被本机改写）。顺序固定：
 * 先看本机开关，再看方向，最后看对端开关，保证界面提示的原因与用户先要解决的问题一致。
 */
fun mediaControlBlock(
    role: Role,
    enabled: Boolean,
    primaryControlsSecondary: Boolean,
    secondaryControlsPrimary: Boolean,
    peerEnabled: Boolean,
): MediaControlBlock {
    if (!enabled) return MediaControlBlock.LOCAL_DISABLED
    if (!mayControlPeer(role, enabled, primaryControlsSecondary, secondaryControlsPrimary)) {
        return MediaControlBlock.DIRECTION_DENIED
    }
    if (!peerEnabled) return MediaControlBlock.PEER_DISABLED
    return MediaControlBlock.ALLOWED
}

/** 本机此刻是否真的可以控制对端音乐（按钮可用 / 可展示对端状态 / 可挂本地媒体镜像的统一判据）。 */
fun canControlPeerMedia(
    role: Role,
    enabled: Boolean,
    primaryControlsSecondary: Boolean,
    secondaryControlsPrimary: Boolean,
    peerEnabled: Boolean,
): Boolean = mediaControlBlock(
    role, enabled, primaryControlsSecondary, secondaryControlsPrimary, peerEnabled
) == MediaControlBlock.ALLOWED

/**
 * 对端是否被允许控制本机的播放。
 *
 * 决定两件事，而且必须是同一个判据，否则会出现「对端以为能控、本机拒收」：
 * 1. 收到 `/media/cmd` 时执行不执行
 * 2. 本机的播放状态要不要推给对端（不推的话对端只能盲按）
 *
 * 信任边界（K-03 / K-04，v1.1-beta8）：这三个入参必须是**本机意愿**。
 * - [role]：本机角色，不再由 `/notif/dir` 静默翻转；
 * - [enabled]：本机音乐控制总开关，对端无法代开；
 * - 两个方向开关：只在总开关为开时才会被 `/media/dir` 采纳。
 * 三者被对端直接改写，这个判据就形同虚设——加固点在链路层，不在这里。
 */
fun peerMayControlMe(
    role: Role,
    enabled: Boolean,
    primaryControlsSecondary: Boolean,
    secondaryControlsPrimary: Boolean,
): Boolean {
    if (!enabled) return false
    return when (role) {
        Role.PRIMARY -> secondaryControlsPrimary
        Role.SECONDARY -> primaryControlsSecondary
    }
}

/** 预设 → 两个单方向开关。 */
fun MediaPreset.toMediaSwitches(): Pair<Boolean, Boolean> = when (this) {
    MediaPreset.PRIMARY_CONTROLS_SECONDARY -> true to false
    MediaPreset.SECONDARY_CONTROLS_PRIMARY -> false to true
    MediaPreset.BOTH -> true to true
    MediaPreset.CUSTOM -> false to true // 兜底，实际以存储值为准
}

/** 两个开关 → 预设。 */
fun mediaSwitchesToPreset(p2s: Boolean, s2p: Boolean): MediaPreset = when {
    p2s && s2p -> MediaPreset.BOTH
    p2s -> MediaPreset.PRIMARY_CONTROLS_SECONDARY
    s2p -> MediaPreset.SECONDARY_CONTROLS_PRIMARY
    else -> MediaPreset.CUSTOM
}
