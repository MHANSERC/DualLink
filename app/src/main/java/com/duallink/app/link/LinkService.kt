package com.duallink.app.link

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.duallink.app.MainActivity
import com.duallink.app.clip.ClipEntrances
import com.duallink.app.clip.ClipSync
import com.duallink.app.m0.hasBtPermissions
import com.duallink.app.module.ModuleRegistry
import com.duallink.app.module.builtin.ClipModule
import com.duallink.app.prefs.Prefs.autoConnect
import com.duallink.app.prefs.Prefs.lastPeerId
import com.duallink.app.prefs.Prefs.lastPeerMac

/**
 * 保活的第一路：`connectedDevice` 前台服务（方案 §7.1）。
 *
 * 为什么链路必须由 Service 持有而不是 Activity：
 * Activity 一退到后台就可能被销毁，链路跟着断。Service + FGS 才能让进程拿到
 * 前台优先级（oom_adj 明显降低），熄屏后不被轻易回收。
 *
 * 注意：FGS 只是「不容易被杀」，不是「杀不死」。国产 ROM 仍会冻结，
 * 所以方案里还有第二路 CDM 关联和第三路 BLE 兜底。
 */
class LinkService : Service() {

    companion object {
        private const val CH_ID = "duallink_service"
        private const val NOTIF_ID = 1001

        /** 「发送剪贴板」按钮的 PendingIntent 请求码，与磁贴侧的值区分开，避免互相覆盖。 */
        private const val REQUEST_CODE_CLIP = 2

        const val ACTION_ENSURE = "ensure"
        const val ACTION_LISTEN = "listen"
        const val ACTION_CONNECT = "connect"
        const val ACTION_DISCONNECT = "disconnect"
        const val EXTRA_MAC = "mac"

        /**
         * 【仅调试】#36 攻击帧注入入口，release 构建不响应（见 onStartCommand 里的 debuggable 判定）。
         * 用法：adb shell am startservice -a debug_inject --es kind replay -n com.duallink.app/.link.LinkService
         */
        /**
     * 剪贴板同步（P2）：把已暂存的对端片段写入本机剪贴板。
     *
     * 只在「通知确认」模式下用到：默认的「收到即写入」由 [com.duallink.app.clip.ClipSync.onIncoming]
     * 直接写剪贴板，不会走这个 action。
     * 由「收到对端剪贴板」通知的 action / contentIntent 投递过来，也就是用户点过之后才进得来。
     * 注意：这条服务路径在部分 ROM（ColorOS）上并不可靠 —— 从通知进来时进程仍可能是后台状态，
     * WRITE_CLIPBOARD 会被 AppOps 静默拦下。新的通知入口已改为拉起
     * [com.duallink.app.clip.ClipApplyActivity] 透明页（用户点击本身就是前台手势），
     * 本 action 只作为历史通知与「明确选择点一下才写」模式的兼容入口保留。
     */
    const val ACTION_APPLY_CLIP = "apply_clip"

    const val ACTION_DEBUG_INJECT = "debug_inject"

    /** 只重发一次常驻通知：模块设置改动后让「发送剪贴板」按钮的显隐立刻跟上，不碰链路。 */
    const val ACTION_REFRESH_NOTIF = "refresh_notif"
        const val EXTRA_KIND = "kind"

        /** 确保服务在跑（拉起前台服务，链路随后由 onCreate 建立）。 */
        fun ensureRunning(ctx: Context) {
            if (!hasBtPermissions(ctx)) {
                LinkHub.log("⚠️ 缺少附近的设备权限，跳过拉起前台服务（等用户在开始界面授权）")
                return
            }
            val i = Intent(ctx, LinkService::class.java).setAction(ACTION_ENSURE)
            ContextCompat.startForegroundService(ctx, i)
        }

        fun listen(ctx: Context) {
            if (!hasBtPermissions(ctx)) {
                LinkHub.log("⚠️ 缺少附近的设备权限，跳过监听")
                return
            }
            ContextCompat.startForegroundService(
                ctx,
                Intent(ctx, LinkService::class.java).setAction(ACTION_LISTEN)
            )
        }

        fun connect(ctx: Context, device: BluetoothDevice) {
            if (!hasBtPermissions(ctx)) {
                LinkHub.log("⚠️ 缺少附近的设备权限，跳过连接")
                return
            }
            val i = Intent(ctx, LinkService::class.java)
                .setAction(ACTION_CONNECT)
                .putExtra(EXTRA_MAC, device.address)
            ContextCompat.startForegroundService(ctx, i)
        }

        fun disconnect(ctx: Context) {
            if (!hasBtPermissions(ctx)) return
            val i = Intent(ctx, LinkService::class.java).setAction(ACTION_DISCONNECT)
            ContextCompat.startForegroundService(ctx, i)
        }
    }

    /** 剪贴板探针的排程器，只服务 [probeClipboard]。 */
    private val clipProbe = Handler(Looper.getMainLooper())

    /**
     * 蓝牙恢复 / 对端 ACL 回来时打断重连退避。
     *
     * 之前蓝牙关闭再打开后要等当前退避到点（实测撞上 8s，最坏 32s）才会重连；
     * 收到 Bluetooth STATE_ON 或本机与已记录对端的 ACL_CONNECTED 时立即唤醒 runLoop 重试。
     */
    private val reconnectReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val wake = when (intent?.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED ->
                    intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1) == BluetoothAdapter.STATE_ON
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    @Suppress("DEPRECATION")
                    val dev = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)
                    val mac = lastPeerMac
                    mac.isNotEmpty() && dev?.address == mac
                }
                else -> false
            }
            if (!wake) return
            if (LinkHub.state == LinkState.RECONNECTING) {
                LinkHub.log("蓝牙/链路状态恢复，立即重连")
                LinkHub.session?.requestReconnectNow()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        LinkHub.init(this)
        // 服务比监听器可能后起（进程重启时监听器先被系统绑回来），
        // 所以这里也挂一次；attach() 是幂等的。
        com.duallink.app.media.MediaBridge.attach(this)
        createChannel()
        // v1.1-beta3 首启「开始界面」补充：Android 12+ 没有 BLUETOOTH_SCAN/CONNECT 时，
        // 系统会拒绝 startForeground(type=connectedDevice) 并抛 SecurityException，
        // 服务创建阶段抛异常会直接崩进程，用户连首启开始界面都看不到（实测 ColorOS 17 必现）。
        // 所以这里先查权限，缺权限就安静退出，等用户在开始界面授权后由主页再次拉起。
        if (!hasBtPermissions(this)) {
            LinkHub.log("⚠️ 缺少附近的设备权限，暂不启动前台服务，等用户授权后再拉起")
            stopSelf()
            return
        }
        goForeground("通知镜像待命")

        // v1.1-beta8（阶段一第 3 项）：前台服务是后台自愈的支点。
        // 服务常驻 → 进程 PID 活着 → NotifGuard 的周期巡检和亮屏/解锁接收器才有效，
        // 否则「后台请求重绑」连发起的机会都没有（beta7 只有 onResume 一个自动触发点）。
        com.duallink.app.notif.NotifGuard.start(this)

        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null) {
            LinkHub.log("❌ 没有蓝牙适配器，服务无法建立链路")
            return
        }
        val s = LinkSession(
            adapter = adapter,
            onFrame = { f -> LinkHub.onFrame(f) },
            onState = { st, msg -> LinkHub.setState(st, msg) },
        ).apply {
            helloProvider = { LinkHub.buildHello(this@LinkService) }
            onPeerHello = { raw -> LinkHub.onPeerHello(raw) }
            onHandshakeConfirmed = { LinkHub.onHandshakeConfirmed() }
            onHeartbeat = { rtt -> LinkHub.lastRttMs = rtt }
            onPeerDevice = { d -> this@LinkService.lastPeerMac = d.address }
            // K-05：注入本机 deviceId，供 /hello 密钥协商使用。
            localDeviceIdProvider = { LinkHub.deviceId }
            // V3（C 档）：注入本机身份密钥（AndroidKeyStore），握手摘要需要本端 idPub。
            localIdentityProvider = { com.duallink.app.security.IdentityKeyStore.get() }
        }
        LinkHub.session = s
        val reconnectFilter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
        }
        runCatching {
            ContextCompat.registerReceiver(this, reconnectReceiver, reconnectFilter, ContextCompat.RECEIVER_EXPORTED)
        }.onFailure { LinkHub.log("⚠️ 注册蓝牙状态接收器失败：${it.message}") }
        LinkHub.log("前台服务已启动（connectedDevice）")

        // 开机 / 进程重启后自动恢复链路。等 3s 让蓝牙协议栈就绪。
        Handler(Looper.getMainLooper()).postDelayed({ autoStartIfConfigured() }, 3000)
    }

    /**
     * 自动重连。传输角色必须两端算出同一个结果，否则会「都当服务端」互相等。
     * 方案 §5.5：按 deviceId 字典序，小的当服务端，大的当客户端。
     */
    private fun autoStartIfConfigured() {
        if (!autoConnect) {
            LinkHub.log("自动重连已关闭")
            return
        }
        if (LinkHub.state != LinkState.IDLE) return

        val mac = lastPeerMac
        if (mac.isEmpty()) {
            LinkHub.log("还没记录过对端，等手动连接一次后即可自动重连")
            return
        }
        val dev = findBonded(mac)
        if (dev == null) {
            LinkHub.log("自动重连失败：找不到已配对设备 $mac")
            return
        }

        val myId = LinkHub.deviceId
        val peerId = lastPeerId
        when {
            peerId.isEmpty() -> {
                LinkHub.log("自动重连：缺少对端 ID（还没握手过），默认作为客户端")
                LinkHub.session?.connect(dev)
            }
            myId < peerId -> {
                // R5：日志显式走 maskedId，不指望 log() 出口兜底 —— 这两行最常被截图发出来
                LinkHub.log("自动重连：本机 ID(${LinkHub.maskedId(myId)}) < 对端(${LinkHub.maskedId(peerId)}) → 作为服务端监听")
                LinkHub.session?.listen()
            }
            else -> {
                LinkHub.log("自动重连：本机 ID(${LinkHub.maskedId(myId)}) > 对端(${LinkHub.maskedId(peerId)}) → 作为客户端连接")
                LinkHub.session?.connect(dev)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // 每次收到命令都确保仍在前台，避免被系统降级
        goForeground(statusText())

        when (intent?.action) {
            ACTION_LISTEN -> {
                // #20：重新开始监听/连接，撤掉上一次的主动断开标记
                LinkHub.clearUserStop()
                LinkHub.session?.listen()
            }
            ACTION_CONNECT -> {
                val mac = intent.getStringExtra(EXTRA_MAC)
                val dev = mac?.let { findBonded(it) }
                if (dev != null) {
                    lastPeerMac = dev.address
                    LinkHub.clearUserStop()
                    LinkHub.session?.connect(dev)
                }
                else LinkHub.log("连接失败：找不到已配对设备 $mac")
            }
            ACTION_DISCONNECT -> {
                // #20：先打「用户主动断开」标记，再关会话。
                // close() 会同步走 setState(IDLE)，标记必须先就位，否则广播时读到的是旧值，
                // 防丢模块就会把这次手动断开当成意外断线报警。
                LinkHub.markUserStop()
                LinkHub.session?.close()
            }
        ACTION_APPLY_CLIP -> ClipSync.applyPending(this)
            ACTION_DEBUG_INJECT -> {
                // 只给 #36 真机验收用：release 构建忽略，避免线上留下攻击入口。
                if (isDebuggable()) {
                    val kind = intent.getStringExtra(EXTRA_KIND).orEmpty()
                    // 剪贴板探针不经过链路，在服务里就地跑完，不占 injectAttack 的用例枚举
                    when (kind) {
                        "clipfg" -> probeClipboard(0L, kind, false)
                        "clipbg" -> probeClipboard(6000L, kind, false)
                        "clipread" -> probeClipboard(0L, kind, true)
                        "clipbgr" -> probeClipboard(6000L, kind, true)
                        else -> {
                            val desc = LinkHub.session?.injectAttack(kind) ?: "跳过：会话未建立"
                            LinkHub.log("调试注入[$kind]：$desc")
                        }
                    }
                } else {
                    LinkHub.log("调试注入已被忽略：release 构建不开放注入入口")
                }
            }
            ACTION_REFRESH_NOTIF -> goForeground(statusText())
            else -> Unit
        }
        return START_STICKY
    }

    /**
     * 【仅调试】剪贴板探针：定案 API 37 上 `READ_CLIPBOARD` / `WRITE_CLIPBOARD`
     * 的 `mode=foreground` 到底挡不挡得住本应用。
     *
     * **写和读必须分两次调用**：两个 op 都是 foreground 模式，若后台写完立刻回读，
     * 「读不到」会被误判成「写不进」。所以 `clipbg` 只写不读，结果一律靠随后
     * 在前台发起的 `clipread` 取回比对 marker。
     *
     * 本机不自报"此刻在前台还是后台"——那个判断不可靠。执行完去读
     * `dumpsys appops --history`，里面有系统自己记的状态字段（fg / bg / fgsvc）。
     *
     * 四个用例：`clipfg` 前台写、`clipbg` 后台写、`clipread` 前台读、`clipbgr` 后台读。
     *
     * @param delayMs 排程延迟，留时间把应用切到后台
     * @param tag     日志标记，同时决定写入内容
     * @param readOnly true = 只回读不写
     */
    private fun probeClipboard(delayMs: Long, tag: String, readOnly: Boolean) {
        val marker = "DLCLIP-$tag-${System.currentTimeMillis()}"
        clipProbe.postDelayed({
            val cm = getSystemService(ClipboardManager::class.java)
            if (cm == null) {
                LinkHub.log("剪贴板探针[$tag]：ClipboardManager 不可用")
                return@postDelayed
            }
            if (readOnly) {
                val back = runCatching {
                    cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()
                }
                LinkHub.log(
                    "剪贴板探针[$tag]：回读=" + (back.getOrNull()?.take(48) ?: "（空/不可读）") +
                        " " + if (back.isSuccess) "" else "异常=${back.exceptionOrNull()}"
                )
            } else {
                val err = runCatching {
                    cm.setPrimaryClip(ClipData.newPlainText("probe", marker))
                }.exceptionOrNull()
                LinkHub.log(
                    "剪贴板探针[$tag]：已写 marker=$marker " +
                        (err?.let { "异常=${it.javaClass.simpleName}:${it.message}" } ?: "无异常")
                )
            }
        }, delayMs)
        LinkHub.log("剪贴板探针[$tag]已排程 ${delayMs}ms 后执行")
    }

    /** 注入入口的开关：只有 debuggable 包才响应 debug_inject。 */
    private fun isDebuggable(): Boolean =
        (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    @Suppress("MissingPermission")
    private fun findBonded(mac: String): BluetoothDevice? = try {
        getSystemService(BluetoothManager::class.java)?.adapter?.bondedDevices?.firstOrNull { it.address == mac }
    } catch (e: SecurityException) {
        null
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(reconnectReceiver) }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    // ---------------------------------------------------------------- 前台通知

    private fun statusText(): String = when (LinkHub.state) {
        LinkState.CONNECTED -> "正在同步通知"
        LinkState.LISTENING -> "等待对端连接"
        LinkState.CONNECTING, LinkState.RECONNECTING -> "正在连接"
        else -> "通知镜像待命"
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CH_ID) != null) return
        val ch = NotificationChannel(
            CH_ID,
            "DualLink 运行状态",
            NotificationManager.IMPORTANCE_MIN,   // 最低优先级，不打扰
        ).apply {
            description = "保持双机链路存活所需的前台服务通知"
            setShowBadge(false)
        }
        nm.createNotificationChannel(ch)
    }

    /** 「发送剪贴板」按钮的落点：透明页拿焦点后读剪贴板（后台读永远是空，见 ClipGrabActivity）。 */
    private fun grabPendingIntent(): PendingIntent =
        ClipEntrances.grabPendingIntent(this, REQUEST_CODE_CLIP)

    private fun goForeground(text: String) {
        val open = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val builder = NotificationCompat.Builder(this, CH_ID)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentTitle("DualLink")
            .setContentText(text)
            .setOngoing(true)
            .setSilent(true)
            .setContentIntent(open)
            .setPriority(NotificationCompat.PRIORITY_MIN)
        // P2 入口②：常驻通知末尾的「发送剪贴板」按钮，下拉面板够不到时走同一条透明页链路。
        // 两个条件同时满足才显示：设置项没关掉按钮，且模块本身没被停用。
        // 少判模块开关会留一个「点了没反应」的死按钮（发送侧会拒绝，但用户先看到的是按钮还在）
        if (ClipModule.notifActionEnabled(this) && ModuleRegistry.isEnabled(this, ClipModule.MODULE_ID)) {
            builder.addAction(0, "发送剪贴板", grabPendingIntent())
        }
        val n: Notification = builder.build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            // 运行中权限被撤销时再调用会抛 SecurityException，这里兜住，避免整个进程崩掉。
            runCatching {
                startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            }.onFailure {
                LinkHub.log("⚠️ 前台服务启动被系统拒绝：${it.message}")
                // 没进前台就自己退出，否则系统会以「startForegroundService 未调 startForeground」崩掉进程
                stopSelf()
            }
        } else {
            runCatching { startForeground(NOTIF_ID, n) }.onFailure {
                LinkHub.log("⚠️ 前台服务启动被系统拒绝：${it.message}")
                stopSelf()
            }
        }
    }
}
