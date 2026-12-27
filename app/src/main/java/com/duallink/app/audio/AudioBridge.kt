package com.duallink.app.audio

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import com.duallink.app.link.LinkHub
import com.duallink.app.m0.hasBtPermissions
import java.lang.reflect.InvocationTargetException

/**
 * 蓝牙耳机流转的蓝牙侧操作层（2026-12-27）。
 *
 * 只做「读状态 + 三个隐藏接口的反射调用」，不含流转流程（流程在 [AudioHandover]）。
 * 反射结论已由 M0 探针在两台 Android 17 真机验证（2026-12-27，仅持 BLUETOOTH_CONNECT）：
 * - `BluetoothA2dp.disconnect(device)` / `BluetoothA2dp.connect(device)`：普通 App 反射可调，返回 true 表示请求已提交；
 * - `BluetoothHeadset.disconnect(device)`：普通 App 反射可调；HFP 断开后 ACL 随之释放（实测 +0.2s）；
 * - `BluetoothHeadset.connect` 需 MODIFY_PHONE_STATE（signature 权限），本模块不使用——耳机 A2DP 连上后 HFP 会自行连上。
 *
 * 三条边界：
 * 1. 反射返回值只代表「请求是否提交」，是否真的连上/断开一律由 [AudioHandover] 按广播与状态回读判定；
 * 2. 隐藏 API 可能随 ROM 收紧 —— 反射失败如实记日志返回 false，不崩、不重试死循环；
 * 3. 日志里的 MAC 一律 [LinkHub.maskedMac] 脱敏，不落完整地址。
 */
object AudioBridge {

    /** 状态读不到（代理未就绪 / 无权限）时的占位值。 */
    const val STATE_UNAVAILABLE: Int = -1

    /** BluetoothClass.Device.Major.AUDIO_VIDEO（0x400）。 */
    private const val MAJOR_AUDIO_VIDEO: Int = 0x00000400

    /** 蓝牙侧设备快照（UI 用；MAC 只带脱敏值，原值仅用于内部调用）。 */
    data class AudioDevice(
        val name: String,
        val address: String,
        val maskedMac: String,
        val a2dpState: Int,
        val hfpState: Int,
    )

    @Volatile
    private var a2dp: BluetoothProfile? = null

    @Volatile
    private var headset: BluetoothProfile? = null

    /** 当前申请代理所绑定的 adapter；蓝牙重启拿到新 adapter 时清掉旧代理。 */
    @Volatile
    private var boundAdapter: BluetoothAdapter? = null

    private val a2dpListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            a2dp = proxy
            LinkHub.log("🎧 蓝牙：A2DP 代理已连接")
        }

        override fun onServiceDisconnected(profile: Int) {
            a2dp = null
            LinkHub.log("🎧 蓝牙：A2DP 代理已断开")
        }
    }

    private val headsetListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            headset = proxy
            LinkHub.log("🎧 蓝牙：HFP 代理已连接")
        }

        override fun onServiceDisconnected(profile: Int) {
            headset = null
            LinkHub.log("🎧 蓝牙：HFP 代理已断开")
        }
    }

    // ---------------------------------------------------------------- 适配器与代理

    private fun adapterOf(ctx: Context): BluetoothAdapter? =
        runCatching { ctx.getSystemService(BluetoothManager::class.java)?.adapter }.getOrNull()

    fun bluetoothOn(ctx: Context): Boolean {
        val adapter = adapterOf(ctx) ?: return false
        return runCatching { adapter.isEnabled }.getOrDefault(false)
    }

    fun a2dpProxyReady(): Boolean = a2dp != null

    fun proxiesReady(): Boolean = a2dp != null && headset != null

    /**
     * 申请 A2DP / HFP 代理（异步，回调到达后状态变就绪）。
     * 返回一句当前状态；缺权限 / 蓝牙没开 / 无适配器时返回原因，不抛异常。
     */
    fun connectProxies(ctx: Context): String {
        val adapter = adapterOf(ctx) ?: return "没有蓝牙适配器"
        if (!hasBtPermissions(ctx)) return "缺少附近的设备权限（BLUETOOTH_CONNECT）"
        if (!runCatching { adapter.isEnabled }.getOrDefault(false)) return "蓝牙未开启"
        if (boundAdapter !== adapter) {
            boundAdapter = adapter
            a2dp = null
            headset = null
        }
        val app = ctx.applicationContext
        if (a2dp == null) {
            val ok = runCatching {
                adapter.getProfileProxy(app, a2dpListener, BluetoothProfile.A2DP)
            }.getOrDefault(false)
            if (!ok) LinkHub.log("🎧 蓝牙：申请 A2DP 代理失败（getProfileProxy=false）")
        }
        if (headset == null) {
            val ok = runCatching {
                adapter.getProfileProxy(app, headsetListener, BluetoothProfile.HEADSET)
            }.getOrDefault(false)
            if (!ok) LinkHub.log("🎧 蓝牙：申请 HFP 代理失败（getProfileProxy=false）")
        }
        return proxyStatus()
    }

    fun proxyStatus(): String =
        "A2DP 代理=${if (a2dp != null) "就绪" else "未就绪"}｜HFP 代理=${if (headset != null) "就绪" else "未就绪"}"

    /** 连接状态文案（界面与日志统一口径；不认识的码保留数字方便排查）。 */
    fun stateText(state: Int): String = when (state) {
        STATE_UNAVAILABLE -> "未就绪"
        BluetoothProfile.STATE_DISCONNECTED -> "未连接"
        BluetoothProfile.STATE_CONNECTING -> "连接中"
        BluetoothProfile.STATE_CONNECTED -> "已连接"
        BluetoothProfile.STATE_DISCONNECTING -> "断开中"
        else -> "未知($state)"
    }

    // ---------------------------------------------------------------- 读状态

    private fun stateOf(proxy: BluetoothProfile?, dev: BluetoothDevice): Int {
        if (proxy == null) return STATE_UNAVAILABLE
        return runCatching { proxy.getConnectionState(dev) }.getOrDefault(STATE_UNAVAILABLE)
    }

    private fun deviceOf(ctx: Context, mac: String): BluetoothDevice? {
        if (!AudioHandoverCodec.isValidMac(mac)) return null
        val adapter = adapterOf(ctx) ?: return null
        return runCatching { adapter.getRemoteDevice(AudioHandoverCodec.normalizeMac(mac)) }.getOrNull()
    }

    fun a2dpState(ctx: Context, mac: String): Int {
        val dev = deviceOf(ctx, mac) ?: return STATE_UNAVAILABLE
        return stateOf(a2dp, dev)
    }

    fun hfpState(ctx: Context, mac: String): Int {
        val dev = deviceOf(ctx, mac) ?: return STATE_UNAVAILABLE
        return stateOf(headset, dev)
    }

    /** 列出本机已配对的音频类设备（耳机 / 音箱等），A2DP 已连接的排前。 */
    @SuppressLint("MissingPermission")
    fun bondedAudioDevices(ctx: Context): List<AudioDevice> {
        val adapter = adapterOf(ctx) ?: return emptyList()
        if (!hasBtPermissions(ctx)) return emptyList()
        val bonded = runCatching { adapter.bondedDevices }.getOrNull().orEmpty()
        return bonded.mapNotNull { d ->
            val major = runCatching { d.bluetoothClass?.majorDeviceClass }.getOrNull()
            if (major != MAJOR_AUDIO_VIDEO) return@mapNotNull null
            val name = runCatching { d.name }.getOrNull().orEmpty()
            val mac = runCatching { d.address }.getOrDefault("")
            if (mac.isEmpty()) return@mapNotNull null
            AudioDevice(
                name = name,
                address = mac,
                maskedMac = LinkHub.maskedMac(mac),
                a2dpState = stateOf(a2dp, d),
                hfpState = stateOf(headset, d),
            )
        }.sortedWith(
            compareByDescending<AudioDevice> { it.a2dpState == BluetoothProfile.STATE_CONNECTED }
                .thenBy { it.name }
        )
    }

    /** 该 MAC 是否与本机配对且属于音频类设备（接收请求时校验，防对端乱指定）。 */
    fun isBondedAudio(ctx: Context, mac: String): Boolean {
        if (!AudioHandoverCodec.isValidMac(mac)) return false
        val adapter = adapterOf(ctx) ?: return false
        if (!hasBtPermissions(ctx)) return false
        val target = AudioHandoverCodec.normalizeMac(mac)
        val bonded = runCatching { adapter.bondedDevices }.getOrNull().orEmpty()
        val dev = bonded.firstOrNull { runCatching { it.address }.getOrNull()?.uppercase() == target } ?: return false
        val major = runCatching { dev.bluetoothClass?.majorDeviceClass }.getOrNull()
        return major == MAJOR_AUDIO_VIDEO
    }

    /** 本机记录里的设备名（接收请求时优先用本地名字，不轻信对端传来的展示文本）。 */
    fun localDeviceName(ctx: Context, mac: String): String? {
        if (!AudioHandoverCodec.isValidMac(mac)) return null
        val adapter = adapterOf(ctx) ?: return null
        if (!hasBtPermissions(ctx)) return null
        val target = AudioHandoverCodec.normalizeMac(mac)
        val bonded = runCatching { adapter.bondedDevices }.getOrNull().orEmpty()
        val dev = bonded.firstOrNull { runCatching { it.address }.getOrNull()?.uppercase() == target } ?: return null
        return runCatching { dev.name }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
    }

    // ---------------------------------------------------------------- 反射调用

    /**
     * 反射调隐藏方法。返回 true 只代表请求被蓝牙栈受理，不代表状态已变。
     * 任一环节失败（代理未就绪 / 取不到设备 / 方法找不到 / invoke 抛异常）都记日志并返回 false。
     */
    private fun callHidden(ctx: Context, what: String, proxy: BluetoothProfile?, method: String, mac: String): Boolean {
        if (proxy == null) {
            LinkHub.log("🎧 蓝牙：$what 失败，代理未就绪")
            return false
        }
        val dev = deviceOf(ctx, mac)
        if (dev == null) {
            LinkHub.log("🎧 蓝牙：$what 失败，取不到设备（${safeMac(mac)}）")
            return false
        }
        val started = System.currentTimeMillis()
        val result = runCatching {
            val m = proxy.javaClass.getMethod(method, BluetoothDevice::class.java)
            m.invoke(proxy, dev) as? Boolean ?: false
        }
        val cost = System.currentTimeMillis() - started
        return if (result.isSuccess) {
            val ok = result.getOrNull() == true
            LinkHub.log("🎧 蓝牙：反射 $what → 返回 $ok（${cost}ms，${safeMac(mac)}）")
            ok
        } else {
            val e = result.exceptionOrNull()
            val root = if (e is InvocationTargetException) (e.targetException ?: e) else e
            LinkHub.log("🎧 蓝牙：反射 $what 异常 ${root?.javaClass?.simpleName}: ${root?.message}")
            false
        }
    }

    private fun safeMac(mac: String): String =
        if (AudioHandoverCodec.isValidMac(mac)) LinkHub.maskedMac(AudioHandoverCodec.normalizeMac(mac))
        else "无效地址"

    /** 反射 `BluetoothA2dp.disconnect(device)`。 */
    fun disconnectA2dp(ctx: Context, mac: String): Boolean =
        callHidden(ctx, "A2DP.disconnect", a2dp, "disconnect", mac)

    /** 反射 `BluetoothA2dp.connect(device)`。 */
    fun connectA2dp(ctx: Context, mac: String): Boolean =
        callHidden(ctx, "A2DP.connect", a2dp, "connect", mac)

    /** 反射 `BluetoothHeadset.disconnect(device)`。 */
    fun disconnectHeadset(ctx: Context, mac: String): Boolean =
        callHidden(ctx, "HFP.disconnect", headset, "disconnect", mac)
}
