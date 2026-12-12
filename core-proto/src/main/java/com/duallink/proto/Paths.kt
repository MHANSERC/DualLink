package com.duallink.proto

/**
 * 帧路径常量（方案 §5.2）。
 *
 * 采用「长度前缀 + 路径路由」而非「类型枚举 + 固定字段」：
 * 新增功能只加新 path，帧头永远不变。
 */
object Paths {
    const val HELLO = "/hello"
    const val ROLE = "/role"
    const val PING = "/ping"
    const val PONG = "/pong"

    const val NOTIF_POST = "/notif/post"
    const val NOTIF_REMOVE = "/notif/remove"
    const val NOTIF_DIR = "/notif/dir"

    // 对账补发（阶段三 #8 / L-02 / V-01）
    // 断链窗口期的通知既发不出去、也消不掉，只能靠握手后「比对两端分别认为对方显示了什么」补。
    // req 由刚建链的一方发起（带本端认为对端应显示的摘要），data 是对端回应（带本端缺哪些）。
    const val SYNC_REQ = "/sync/req"
    const val SYNC_DATA = "/sync/data"

    // 音乐播放控制（方案 §5.8）——与通知镜像完全独立的一套方向开关
    const val MEDIA_CMD = "/media/cmd"      // 远程控制指令（播放/暂停/切歌）
    const val MEDIA_STATE = "/media/state"  // 本机当前播放状态（给对端画 mini player）
    const val MEDIA_DIR = "/media/dir"      // 音乐控制方向配置（和 /notif/dir 同构）

    const val FIND_RING = "/find/ring"
    const val FIND_STOP = "/find/stop"
    const val POKE = "/poke"
    const val BATTERY = "/battery"
}
