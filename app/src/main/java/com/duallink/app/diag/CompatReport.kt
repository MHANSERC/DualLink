package com.duallink.app.diag

import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import com.duallink.app.link.BootReceiver
import com.duallink.app.link.LinkHub
import com.duallink.app.m0.hasBtPermissions
import com.duallink.app.prefs.Prefs
import com.duallink.app.rom.RomGuide
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 兼容性自检报告：为「把 APK 分发出去让别人测」建一条最小反馈回路。
 *
 * 目标机上没有 adb、没有开发者在场，唯一能拿到的证据就是这段文本。所以：
 * 1. 字段全部 runCatching —— 报告本身绝不允许崩，否则反馈也断了；
 * 2. 只读、不改任何状态，用户点「复制」不会产生副作用；
 * 3. 覆盖「能不能收通知」和「能不能活下来」两类关键判据，这两类是国产 ROM
 *    最常见的失效点（通知被折叠 / 进程被冻结）。
 */
object CompatReport {

    fun appVersion(ctx: Context): String = runCatching {
        val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        val debuggable = (ctx.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        "${info.versionName}（code ${info.longVersionCode}，${if (debuggable) "debug" else "release"}）"
    }.getOrDefault("未知")

    fun modelLine(): String {
        val manu = runCatching {
            Build.MANUFACTURER.replaceFirstChar { it.uppercase() }
        }.getOrDefault("?")
        return "$manu ${Build.MODEL} / Android ${Build.VERSION.RELEASE}"
    }

    fun build(ctx: Context): String {
        val guide = runCatching { RomGuide.detect(ctx) }.getOrNull()
        val sb = StringBuilder()
        sb.appendLine("=== DualLink 兼容性报告 ===")
        sb.appendLine("时间：" + now())
        sb.appendLine("App：" + appVersion(ctx))
        sb.appendLine(
            "SDK：target " + sdk(ctx) + " / min " + minSdk(ctx) + " / 系统 " + Build.VERSION.SDK_INT
        )
        sb.appendLine()
        sb.appendLine("[设备]")
        sb.appendLine("厂商：" + Build.MANUFACTURER + "｜品牌：" + Build.BRAND)
        sb.appendLine("机型：" + Build.MODEL + "｜设备：" + Build.DEVICE + "｜产品：" + Build.PRODUCT)
        sb.appendLine("系统串：" + Build.DISPLAY)
        sb.appendLine(
            "ROM 识别：" + (guide?.rom?.label ?: "识别失败") +
                "（依据：" + (guide?.evidence ?: "-") + "）"
        )
        sb.appendLine()
        sb.appendLine("[关键权限]")
        sb.appendLine("蓝牙权限：" + flag(hasBtPermissions(ctx)))
        sb.appendLine("通知使用权：" + flag(Prefs.isNotificationAccessGranted(ctx)))
        sb.appendLine("允许发通知：" + flag(canPostNotifications(ctx)))
        sb.appendLine("电池优化豁免：" + flag(RomGuide.isBatteryOptimizationIgnored(ctx)))
        sb.appendLine("敏感通知权限位：" + sensitiveNotifOp(ctx))
        sb.appendLine()
        sb.appendLine("[链路]")
        sb.appendLine("连接状态：" + LinkHub.state)
        sb.appendLine("通知监听器：" + if (LinkHub.listenerConnected) "在线" else "掉线")
        sb.appendLine("心跳：" + if (LinkHub.lastRttMs >= 0) "${LinkHub.lastRttMs}ms" else "—")
        sb.appendLine("开机自启组件：" + componentState(ctx, BootReceiver::class.java))
        sb.appendLine()
        sb.appendLine("[诊断建议]")
        for (line in hints(ctx, guide)) sb.appendLine("- " + line)
        sb.appendLine()
        sb.appendLine("（把以上内容整段发回给开发者即可）")
        return sb.toString()
    }

    private fun now(): String = runCatching {
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
    }.getOrDefault("-")

    private fun sdk(ctx: Context): Int =
        runCatching { ctx.applicationInfo.targetSdkVersion }.getOrDefault(-1)

    private fun minSdk(ctx: Context): Int =
        runCatching { ctx.applicationInfo.minSdkVersion }.getOrDefault(-1)

    private fun flag(v: Boolean) = if (v) "OK" else "缺失"

    private fun canPostNotifications(ctx: Context): Boolean = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) true
        else ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    /**
     * 部分 ROM（KDE Connect / otphelper 均已确认）会把第三方 App 的「敏感通知」
     * 默认判为 ignored，表现就是「通知使用权明明开了，却一条也读不到」。
     * 这里把系统判定读出来，避免外部测试者只能报「收不到」。
     */
    private fun sensitiveNotifOp(ctx: Context): String = runCatching {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return "需 Android 10+"
        val aom = ctx.getSystemService(AppOpsManager::class.java)
            ?: return "读取不到 AppOpsManager"
        @Suppress("DEPRECATION")
        val mode = aom.unsafeCheckOpNoThrow(
            "RECEIVE_SENSITIVE_NOTIFICATIONS",
            Process.myUid(),
            ctx.packageName,
        )
        when (mode) {
            AppOpsManager.MODE_ALLOWED -> "allowed"
            AppOpsManager.MODE_IGNORED -> "ignored（读不到第三方通知，需手动放行）"
            AppOpsManager.MODE_ERRORED -> "errored"
            AppOpsManager.MODE_DEFAULT -> "default（跟随系统默认）"
            else -> "mode=$mode"
        }
    }.getOrDefault("无法读取")

    private fun componentState(ctx: Context, cls: Class<*>): String = runCatching {
        val c = ComponentName(ctx, cls)
        when (ctx.packageManager.getComponentEnabledSetting(c)) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> "已启用"
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED -> "已禁用（厂家省电可能会关掉）"
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER -> "被用户/管家禁用"
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED_UNTIL_USED -> "待使用时启用"
            else -> "默认（启用）"
        }
    }.getOrDefault("未知")

    private fun hints(ctx: Context, guide: RomGuide.Guide?): List<String> {
        val out = mutableListOf<String>()
        if (!Prefs.isNotificationAccessGranted(ctx)) {
            out += "通知使用权未开：镜像功能完全不可用，先点「开启通知使用权」"
        }
        if (!canPostNotifications(ctx)) {
            out += "POST_NOTIFICATIONS 未授予：对端推来的镜像通知会被系统丢弃"
        }
        if (!RomGuide.isBatteryOptimizationIgnored(ctx)) {
            out += "电池优化未豁免：熄屏后进程可能被冻结，先点「忽略电池优化」"
        }
        val op = sensitiveNotifOp(ctx)
        if (op.startsWith("ignored") || op.startsWith("errored")) {
            out += "敏感通知权限位异常（$op）：用 adb 执行 cmd appops set --user 0 " +
                ctx.packageName + " RECEIVE_SENSITIVE_NOTIFICATIONS allow"
        }
        if (!LinkHub.listenerConnected) {
            out += "通知监听器掉线：进入通知使用权页面先关再开一次（国产 ROM 重装后常见）"
        }
        if (guide != null && guide.rom != RomGuide.Rom.AOSP) {
            out += "省电与自启动设置请按「省电设置」卡片里的 ${guide.rom.short} 步骤逐条做完"
        }
        if (out.isEmpty()) out += "各项关键条件均已满足，可直接进入连通与镜像测试"
        return out
    }
}
