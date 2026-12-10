package com.duallink.app.notif

import android.app.Notification
import android.content.ComponentName
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.duallink.app.link.LinkHub
import com.duallink.app.media.MediaBridge
import com.duallink.proto.NotifPayload

/**
 * 通知监听器（M0 第 3 项的核心）。
 *
 * 三个必须做对的点：
 *
 * 1. **防环**：绝不能把本机自己镜像出来的通知再发回去，否则两台机无限互相转发。
 *    用「跳过自己包名 + 跳过 duallink: 前缀 tag」双保险。
 *
 * 2. **过滤 group summary**：微信/QQ 会同时发 summary 和子通知，不滤掉会出现重复条目。
 *
 * 3. **自愈**：实测 HyperOS 上监听器会「假在线」（授权位在、live 列表没有），
 *    onNotificationPosted 永不触发。onListenerDisconnected 里主动 requestRebind()。
 */
class NotifListenerService : NotificationListenerService() {

    companion object {
        @Volatile
        private var instance: NotifListenerService? = null

        /**
         * 主动请求系统重绑。返回 false 说明重绑失败（只能去系统设置里重开授权）。
         *
         * 用反射而不是直接调用：requestRebind 在部分 SDK（含本项目用的 API 37）里
         * 已不在公开方法表里，直接调用编译不过。反射失败也只是退化为手动修复，不影响主流程。
         */
        fun forceRebind(): Boolean {
            val s = instance ?: return false
            return try {
                val m = NotificationListenerService::class.java
                    .getMethod("requestRebind", ComponentName::class.java)
                m.invoke(s, ComponentName(s, NotifListenerService::class.java))
                true
            } catch (t: Throwable) {
                false
            }
        }

        fun hasInstance(): Boolean = instance != null
    }

    private val main = Handler(Looper.getMainLooper())

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        LinkHub.listenerConnected = true
        LinkHub.log("✅ 通知监听器已连接")
        // 通知使用权是读媒体会话的「钥匙」（MediaSessionManager.getActiveSessions
        // 接受已启用的监听器 ComponentName），所以每次连上都顺手挂一次媒体桥。
        // 这里是唯一能保证权限一定就绪的时机 —— 放在服务 onCreate 里可能太早。
        val ok = MediaBridge.attach(this)
        LinkHub.log(if (ok) "🎵 媒体控制已就绪" else "🎵 媒体控制不可用（读不到播放会话）")
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        LinkHub.listenerConnected = false
        LinkHub.log("⚠️ 通知监听器已断开，3s 后请求重绑")
        // 不能立刻重绑，否则会和系统的重连流程打转
        main.postDelayed({ forceRebind() }, 3000)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        val payload = buildPayload(sbn) ?: return
        LinkHub.onLocalNotification(payload)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        val payload = buildPayload(sbn) ?: return
        // 消除帧和镜像帧走同一套方向开关：没发出去过的通知，对端根本没有，
        // 发消除帧是空转。对端 cancel 是幂等的，不会出错只会白跑。
        LinkHub.onLocalNotificationRemoved(payload)
    }

    /**
     * 从 sbn 提取镜像载荷；返回 null 表示这条通知没有镜像价值。
     *
     * post 和 remove 必须共用同一套过滤（防环 / group summary / 标题正文全空），
     * 否则会出现「post 时被滤掉、remove 时照样发」的空转帧 —— 两边各写一份迟早漂移。
     */
    private fun buildPayload(sbn: StatusBarNotification): NotifPayload? {
        // 防环双保险之一：跳过自己镜像出去的通知（另一保险是 tag 前缀）
        if (sbn.packageName == packageName) return null
        if (sbn.tag?.startsWith(NotifRenderer.TAG_PREFIX) == true) return null

        val n = sbn.notification ?: return null
        if ((n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return null

        val extras = n.extras ?: return null
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val big = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()

        // 标题正文全空的通知（纯进度条、媒体控制）没有镜像价值
        if (title.isBlank() && text.isBlank()) return null

        return NotifPayload(
            id = sbn.key,
            pkg = sbn.packageName,
            app = appLabel(sbn.packageName),
            title = title,
            text = text,
            big = big,
            cat = n.category.orEmpty(),
            ts = sbn.postTime,
            dismissible = sbn.isClearable,
        )
    }

    private fun appLabel(pkg: String): String = try {
        val pm = packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        pkg
    }
}
