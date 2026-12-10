package com.duallink.app.link

import android.companion.AssociationInfo
import android.companion.CompanionDeviceService
import android.os.Build
import androidx.annotation.RequiresApi
import com.duallink.app.prefs.Prefs.lastPeerMac

/**
 * 保活第①层：CDM 关联（方案 §7.1，首选路径）。
 *
 * 建立 CDM 关联后，对端在附近时系统会**自动绑定本服务**，进程变成 perceptible
 * 并获得 Doze 免疫 —— 而且不需要常驻通知。这是三路保活里最优雅的一路。
 *
 * 实测结论（2026-12-09，Xiaomi 17 Max ↔ Redmi Note 12 Turbo）：
 * - **手机↔手机可用**。之前的「CDM 对手机无效」判断是错的：对端手机只要开着蓝牙，
 *   就会在 BLE 广播里带出自己的设备名，因此会出现在 CDM 选择器里。
 * - 前提是 `AssociationRequest.setNotifyOnDeviceNearby(true)`。不设的话关联能建成
 *   （`dumpsys companiondevice` 里看得到），但系统**永远不会绑定本服务**，
 *   本类的两个回调一次都不会触发，等于白关联。
 * - 选择器里会同时出现对端的 **Wi-Fi 热点**（`android.net.wifi.ScanResult`），
 *   那一项对 RFCOMM 无用，必须选蓝牙那一项。
 */
@RequiresApi(Build.VERSION_CODES.S)
class DualLinkCompanionService : CompanionDeviceService() {

    override fun onDeviceAppeared(associationInfo: AssociationInfo) {
        super.onDeviceAppeared(associationInfo)
        LinkHub.init(this)
        val mac = associationInfo.deviceMacAddress?.toString() ?: "?"
        val name = associationInfo.displayName?.toString() ?: "未知"
        val isOurPeer = mac.equals(lastPeerMac, ignoreCase = true)
        LinkHub.log(
            "🔗 CDM：对端出现在附近「$name」$mac" +
                if (isOurPeer) "（就是链路对端）→ 确保链路运行" else "（非链路对端，忽略）"
        )
        // 系统已把我们拉起来，顺手确保前台服务和链路在跑。
        // 进程若之前被杀，onCreate 里的 3s 延迟自动重连会接手；进程若还活着，
        // 这里不会打断它自己的退避重连（autoStartIfConfigured 只在 IDLE 时动作）。
        runCatching { LinkService.ensureRunning(this) }
    }

    override fun onDeviceDisappeared(associationInfo: AssociationInfo) {
        super.onDeviceDisappeared(associationInfo)
        val mac = associationInfo.deviceMacAddress?.toString() ?: "?"
        LinkHub.log("🔗 CDM：对端离开附近（id=${associationInfo.id} $mac）")
    }
}
