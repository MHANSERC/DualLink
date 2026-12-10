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

    // 音乐播放控制（方案 §5.8）——与通知镜像完全独立的一套方向开关
    const val MEDIA_CMD = "/media/cmd"      // 远程控制指令（播放/暂停/切歌）
    const val MEDIA_STATE = "/media/state"  // 本机当前播放状态（给对端画 mini player）
    const val MEDIA_DIR = "/media/dir"      // 音乐控制方向配置（和 /notif/dir 同构）

    const val FIND_RING = "/find/ring"
    const val FIND_STOP = "/find/stop"
    const val POKE = "/poke"
    const val BATTERY = "/battery"
}
