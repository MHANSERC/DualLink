package com.duallink.app.notif

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.SystemClock
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.duallink.app.link.LinkHub
import com.duallink.app.media.MediaBridge
import com.duallink.app.module.ModuleRegistry
import com.duallink.app.prefs.Prefs.notifAvatarBadge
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
        private const val TAG = "DL-NotifListener"

        @Volatile
        private var instance: NotifListenerService? = null

        /** 重绑节流：同一进程内最多每 30s 触发一次（onResume 频繁前后台切换也不会刷爆系统）。 */
        private const val REBIND_MIN_INTERVAL_MS = 30_000L

        @Volatile
        private var lastRebindAtMs = 0L

        /**
         * 主动请求系统重新绑定通知监听器。
         *
         * 与旧实现（反射版 forceRebind）的区别：
         * 1. 走 API 24+ 的公开静态方法 requestRebind(ComponentName)，不反射、不需要实例，
         *    不受 API 37 隐藏方法表变化影响；旧实现反射失败时会静默返回 false。
         * 2. **不依赖 instance**。备用机的 ServiceRecord.app=null，系统从未完成 bind，
         *    instance 永远是 null —— 旧写法「实例为空就直接 return」恰好把最需要自愈的
         *    场景挡在门外，等于永远不自愈。
         *
         * @param ctx    任意 Context（内部取 applicationContext）
         * @param reason 触发来源，仅用于日志定位：onResume / manual / onListenerDisconnected
         * @return true 表示重绑请求已发出；是否真的绑上要看 1.5s 后的 hasInstance()
         */
        fun requestRebind(ctx: Context, reason: String): Boolean {
            val now = SystemClock.elapsedRealtime()
            val gap = now - lastRebindAtMs
            if (gap in 0 until REBIND_MIN_INTERVAL_MS) {
                LinkHub.log("重绑节流中，跳过本次触发（$reason，距上次 ${gap / 1000}s）")
                return false
            }
            lastRebindAtMs = now
            val comp = ComponentName(ctx.applicationContext, NotifListenerService::class.java)
            LinkHub.log("尝试重新绑定通知监听器（$reason）")
            return try {
                NotificationListenerService.requestRebind(comp)
                // 实测：ColorOS 移植包上 bind 完成有延迟（onResume 触发后约 10s 才真正绑上），
                // 只在 1.5s 判一次会误报「仍未连接」，所以从 1.5s 起连续补检（1.5s / 3.5s / 6s / 10s / 15s），
                // 命中即报已连接，最后一次仍为空才下「仍未连接」的结论。
                val h = Handler(Looper.getMainLooper())
                val gaps = longArrayOf(2000L, 2500L, 4000L, 5000L)
                var idx = 0
                val checker = object : Runnable {
                    override fun run() {
                        if (instance != null) {
                            LinkHub.log("重新绑定结果：已连接")
                            return
                        }
                        if (idx < gaps.size) {
                            h.postDelayed(this, gaps[idx])
                            idx += 1
                        } else {
                            LinkHub.log("重新绑定结果：仍未连接")
                        }
                    }
                }
                h.postDelayed(checker, 1500L)
                true
            } catch (t: Throwable) {
                LinkHub.log("重新绑定请求异常：${t.javaClass.simpleName}: ${t.message}")
                false
            }
        }

        fun hasInstance(): Boolean = instance != null

        /**
         * 向系统申请 / 撤销本监听器的「通知音效抑制」（#21 靠近自动静音）。
         *
         * 传入 `HINT_HOST_DISABLE_NOTIFICATION_EFFECTS` 时，系统在本监听器绑定期间关闭通知音效：
         * 通知不响铃、不震动，通知本身照常显示，来电铃声不受影响。传 0 撤销全部 hints。
         *
         * 系统只受理处于绑定状态的监听器；没有实例（含空壳）时返回 false，
         * 由调用方在 [onListenerConnected] 之后重试——系统解绑时 hints 会自动清空。
         */
        fun applyListenerHints(hints: Int): Boolean {
            val s = instance ?: return false
            return try {
                s.requestListenerHints(hints)
                true
            } catch (t: Throwable) {
                Log.w(TAG, "requestListenerHints($hints) 失败：${t.javaClass.simpleName}: ${t.message}")
                false
            }
        }

        /**
         * 阶段三 #9：连接探针 —— 实例非空 ≠ 真在收通知。
         *
         * `getActiveNotifications()` 是 NotificationListenerService 的受保护接口，
         * 系统只在本服务确实处于 connected 状态时放行；空壳实例（ServiceRecord 还挂着、
         * 回调早已不派发，ColorOS 静默解绑后常见）调用会抛 SecurityException /
         * IllegalStateException。所以它比 `instance != null` 更接近「真活」，
         * 而且不依赖有没有外部通知流量 —— 这正是单看「最近收通知时间戳」的盲区。
         */
        fun probeConnected(): Boolean = instance != null && probeError() == null

        /** 探针失败的异常摘要；连接正常时返回 null。 */
        fun probeError(): String? {
            val s = instance ?: return "无实例"
            return try {
                s.activeNotifications
                null
            } catch (t: Throwable) {
                // SecurityException：系统认为本服务根本没连接（空壳的典型表现）
                // IllegalStateException：连接尚未完成（进程刚起时的正常过渡态）
                Log.d(TAG, "连接探针失败：${t.javaClass.simpleName}: ${t.message}")
                "${t.javaClass.simpleName}: ${t.message}"
            }
        }
    }

    private val main = Handler(Looper.getMainLooper())

    /**
     * 头像校准：最近一次已发载荷快照（按通知 key，LRU 上限 [NotifCalibration.MAX_TRACKED]）。
     * 只在通知到达后的短窗口内使用，不落盘、不常驻增长。
     */
    private val calibLock = Any()
    private val lastPayloads = object : LinkedHashMap<String, NotifPayload>(8, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, NotifPayload>,
        ): Boolean = size > NotifCalibration.MAX_TRACKED
    }
    private val pendingCalibs = HashMap<String, Runnable>()

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onDestroy() {
        instance = null
        main.removeCallbacksAndMessages(null)
        synchronized(calibLock) {
            pendingCalibs.clear()
            lastPayloads.clear()
        }
        super.onDestroy()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        LinkHub.listenerConnected = true
        // v1.1-beta8：把「真活」时刻回填给守护模块，主页据此把连续失败计数清零，
        // 避免已恢复却还挂着「自愈 N 次未生效」的旧文案。
        NotifGuard.noteListenerConnected()
        LinkHub.log("✅ 通知监听器已连接")
        // 通知使用权是读媒体会话的「钥匙」（MediaSessionManager.getActiveSessions
        // 接受已启用的监听器 ComponentName），所以每次连上都顺手挂一次媒体桥。
        // 这里是唯一能保证权限一定就绪的时机 —— 放在服务 onCreate 里可能太早。
        val ok = MediaBridge.attach(this)
        LinkHub.log(if (ok) "🎵 媒体控制已就绪" else "🎵 媒体控制不可用（读不到播放会话）")
        // #21：系统解绑时已把本监听器申请过的 hints 清空，重绑后要让关心的模块重新申请。
        // 放在最后：此时监听器已真正 connected，模块回调里 requestListenerHints 才会被受理。
        ModuleRegistry.broadcastListenerConnected()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        LinkHub.listenerConnected = false
        LinkHub.log("⚠️ 通知监听器已断开，3s 后请求重绑")
        // 不能立刻重绑，否则会和系统的重连流程打转
        main.postDelayed({ requestRebind(this, "onListenerDisconnected") }, 3000)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        // 先只做轻量解析（标题/正文/时间，不碰图标与头像）；方向与白名单由 LinkHub 判定，
        // 只有真正要发时才在 enrich 回调里做耗时的头像截取 + WebP 编码（2026-12-22 省电收口）。
        val base = buildPayload(sbn, withIcons = false) ?: return
        // 同一 key 的更新若 postTime 没变但内容变了（微信会出现），顺延 ts 防对端去重丢弃
        val accepted = LinkHub.onLocalNotification(base) { header ->
            alignWithPrevious(enrichPayload(sbn, header))
        } ?: return
        scheduleAvatarCalibration(accepted)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        cancelAvatarCalibration(sbn.key)
        // 消除帧只靠 id / ts 定位，不需要提取会话头像与来源图标：跳过图标编码
        val payload = buildPayload(sbn, withIcons = false) ?: return
        // 消除帧和镜像帧走同一套方向开关：没发出去过的通知，对端根本没有，
        // 发消除帧是空转。对端 cancel 是幂等的，不会出错只会白跑。
        LinkHub.onLocalNotificationRemoved(payload)
    }

    /** 同 key 更新去重校准：ts 未变但内容变了就顺延 ts，并记录本次已发快照。 */
    private fun alignWithPrevious(p: NotifPayload): NotifPayload {
        val prev = synchronized(calibLock) { lastPayloads[p.id] }
        val out = if (prev != null && NotifCalibration.shouldBumpTs(prev, p)) {
            val fixed = p.copy(ts = NotifCalibration.bumpedTs(prev, p))
            LinkHub.log("头像校准：${p.app} 同 ts 内容有变，ts 顺延 ${prev.ts}→${fixed.ts} 防对端去重丢弃")
            fixed
        } else {
            p
        }
        synchronized(calibLock) { lastPayloads[out.id] = out }
        return out
    }

    /**
     * 延迟复查活跃通知：微信偶发「正文已更新、大图标还是上一条消息的头像」，
     * 等应用把通知字段补齐后重读一次，发现与已发快照不同就补发修正帧（ts 顺延防去重丢弃）。
     * 只对聊天软件（可能带头像）排程；通知已撤销则不再补发。
     */
    private fun scheduleAvatarCalibration(p: NotifPayload) {
        if (!NotifAvatar.isChatPkg(p.pkg)) return
        // 头像角标总开关关闭时无需延迟复查（本次载荷也没带头像）
        if (!applicationContext.notifAvatarBadge) return
        val key = p.id
        val task = Runnable { calibrateAvatar(key) }
        synchronized(calibLock) {
            pendingCalibs.put(key, task)?.let { main.removeCallbacks(it) }
            main.postDelayed(task, NotifCalibration.DELAY_MS)
        }
    }

    private fun cancelAvatarCalibration(key: String) {
        synchronized(calibLock) {
            pendingCalibs.remove(key)?.let { main.removeCallbacks(it) }
            lastPayloads.remove(key)
        }
    }

    private fun calibrateAvatar(key: String) {
        // 延迟窗口内用户可能刚把总开关关掉：关掉就不补发了
        if (!applicationContext.notifAvatarBadge) return
        val last = synchronized(calibLock) {
            pendingCalibs.remove(key)
            lastPayloads[key]
        } ?: return
        val active = runCatching { activeNotifications }.getOrNull()
            ?.firstOrNull { it.key == key } ?: return
        val fresh = buildPayload(active) ?: return
        if (!NotifCalibration.needsCorrection(last, fresh)) return
        val corrected = fresh.copy(ts = NotifCalibration.bumpedTs(last, fresh))
        synchronized(calibLock) { lastPayloads[key] = corrected }
        LinkHub.log(
            "头像校准：${fresh.app}「${fresh.title}」活跃通知已变化" +
                "（头像 ${last.avatar.length}B→${fresh.avatar.length}B），补发修正帧"
        )
        LinkHub.onLocalNotification(corrected)
    }

    /**
     * 从 sbn 提取镜像载荷；返回 null 表示这条通知没有镜像价值。
     *
     * post 和 remove 必须共用同一套过滤（防环 / group summary / 标题正文全空），
     * 否则会出现「post 时被滤掉、remove 时照样发」的空转帧 —— 两边各写一份迟早漂移。
     */
    private fun buildPayload(sbn: StatusBarNotification, withIcons: Boolean = true): NotifPayload? {
        // 防环双保险之一：跳过自己镜像出去的通知（另一保险是 tag 前缀）
        if (sbn.packageName == packageName) return null
        if (sbn.tag?.startsWith(NotifRenderer.TAG_PREFIX) == true) return null

        val n = sbn.notification ?: return null
        if ((n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return null

        val extras = n.extras ?: return null
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val big = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()

        // 多行正文：QQ/微信把同一会话的多条消息塞在 InboxStyle 的 EXTRA_TEXT_LINES 里，
        // 只读 EXTRA_TEXT 往往拿到的是一个未读计数（"2"），对端摊开就是一排数字。
        // 这里把多行用 \n 拼进 big —— 协议不动，老版本对端当作整段大文本照样能显示。
        val textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.mapNotNull { it?.toString()?.trim() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            .orEmpty()
        val bigOut = when {
            textLines.size >= 2 -> textLines.joinToString("\n")
            big.isNotBlank() -> big
            textLines.size == 1 -> textLines.first()
            else -> ""
        }

        // 标题正文全空的通知（纯进度条、媒体控制）没有镜像价值
        if (title.isBlank() && text.isBlank() && bigOut.isBlank()) return null

        return NotifPayload(
            id = sbn.key,
            pkg = sbn.packageName,
            app = appLabel(sbn.packageName),
            title = title,
            text = text,
            big = bigOut,
            cat = n.category.orEmpty(),
            ts = sbn.postTime,
            dismissible = sbn.isClearable,
            // 只有聊天软件才带会话头像（QQ/微信/短信的 largeIcon 就是头像）；失败返回空串
            // 总开关关闭后本机不再提取/传输头像（连缩放编码都省掉）；
            // withIcons=false 时连提取都不做（过滤前 / 消除帧场景）
            avatar = if (withIcons && applicationContext.notifAvatarBadge) {
                NotifAvatar.encodeFromExtras(this, sbn.packageName, extras)
            } else {
                ""
            },
            // 来源 App 图标：接收端本机没装来源 App 时兜底，避免回退成 DualLink 自己的图标
            appIcon = if (withIcons) NotifAppIcon.encode(this, sbn.packageName) else "",
        )
    }

    /**
     * 给已通过方向 / 白名单过滤的载荷补上耗时字段（会话头像 + 来源 App 图标）。
     * 只在 [LinkHub.onLocalNotification] 的 enrich 回调里调用，过滤掉的通知不再白做编码。
     */
    private fun enrichPayload(sbn: StatusBarNotification, header: NotifPayload): NotifPayload {
        val extras = sbn.notification?.extras
        val avatar = if (extras != null && applicationContext.notifAvatarBadge) {
            NotifAvatar.encodeFromExtras(this, sbn.packageName, extras)
        } else {
            ""
        }
        return header.copy(
            avatar = avatar,
            appIcon = NotifAppIcon.encode(this, sbn.packageName),
        )
    }

    private fun appLabel(pkg: String): String = try {
        val pm = packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        pkg
    }
}
