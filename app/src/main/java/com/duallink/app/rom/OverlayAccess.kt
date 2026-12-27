package com.duallink.app.rom

import android.app.AppOpsManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Process
import android.provider.Settings
import java.util.Locale

/**
 * 「显示在其他应用上层」（[android.Manifest.permission.SYSTEM_ALERT_WINDOW]）的检查与授权引导。
 *
 * 为什么剪贴板模块需要它：ColorOS 17 / HyperOS 4 实测都把剪贴板读写做成 AppOps 门
 * （`op=30` 写、`op=29` 读），判定依据是「调用进程有没有可见窗口」。后台进程两条门都过不去：
 * 写入可能被静默拦下（`setPrimaryClip` 不抛异常），回读永远拿到空或旧内容，
 * 于是应用侧只能给出「未确认」，无法把「真写进去了」和「压根没写」分开。
 *
 * 授权后进程带上可见身份，后台写入与回读才有机会通过，判定结果才会和真实写入一致。
 * 这是 appop 类权限：不弹系统授权框、不走 [android.app.Activity.requestPermissions]，
 * 只能把用户送到系统设置页手动打开，因此这里提供「检测 + 跳转」两件最小的事。
 *
 * 未授权不是错误：调用方必须继续走既有的「直接写入 → 透明页 → 通知」三段式兜底。
 */
object OverlayAccess {

    /** 通知里「开启后台可见」动作的 requestCode，与剪贴板其它入口的码段错开。 */
    const val REQUEST_CODE_OVERLAY = 5

    /** 「后台弹出界面」引导动作的 requestCode，与其它入口错开。 */
    const val REQUEST_CODE_BACKGROUND_START = 6

    /** 当前是否已授权「显示在其他应用上层」。取不到就按未授权处理，宁可多走兜底也不误判。 */
    fun isGranted(ctx: Context): Boolean = runCatching { Settings.canDrawOverlays(ctx) }.getOrDefault(false)

    /** 日志与说明页统一用这一句话描述当前可见身份，避免各处口径不一。 */
    fun label(ctx: Context): String =
        if (isGranted(ctx)) "后台可见：已授权「显示在其他应用上层」" else "后台受限：未授权「显示在其他应用上层」"

    /**
     * 系统设置落点：优先「本应用的悬浮窗授权页」，ROM 上解析不到时退回应用详情页。
     *
     * 为什么要 resolution 判一次：部分 ROM（含个别 ColorOS 定制包）没有实现
     * [Settings.ACTION_MANAGE_OVERLAY_PERMISSION] 的带包名形式，直接 startActivity 会抛
     * ActivityNotFoundException，让用户点一下就闪退比不给入口更糟。
     */
    fun settingsIntent(ctx: Context): Intent {
        val overlay = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${ctx.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val resolvable = runCatching { ctx.packageManager.resolveActivity(overlay, 0) }.getOrNull() != null
        if (resolvable) return overlay
        return Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${ctx.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /**
     * 通知动作用的 PendingIntent。
     *
     * 落点必须是 Activity（系统设置页）：用户点这一下本身是前台手势，系统才允许跳出去；
     * 用 `getService` 在后台起服务会被后台启动限制拦下，用户点了没反应。
     */
    fun settingsPendingIntent(ctx: Context, requestCode: Int = REQUEST_CODE_OVERLAY): PendingIntent =
        PendingIntent.getActivity(
            ctx,
            requestCode,
            settingsIntent(ctx),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /** 应用内主动引导（说明页/设置入口调用）。返回 false 表示连回退落点都起不来。 */
    fun openSettings(ctx: Context): Boolean =
        runCatching { ctx.startActivity(settingsIntent(ctx)); true }.getOrDefault(false)

    // ------------------------------------------------------------ 小米系 ROM 的第二道门

    /**
     * 是否小米系 ROM（MIUI / HyperOS）。
     *
     * 为什么单独判一次：实测 HyperOS 4 上「显示在其他应用上层」已授权（`canDrawOverlays=true`），
     * 后台 `setPrimaryClip` 依然过不去、回读同样拿不到内容，自动拉起透明页也被
     * `Background activity launch blocked` 拦掉；再去系统里放开 MIUI 自己的
     * 「后台弹出界面」（`MIUIOP 10021`）之后，透明页才起得来、回读才一致。
     * 也就是这台机器上「显示在其他应用上层」只解决了半程，另半程在 ROM 私有开关里。
     */
    fun isMiuiFamily(): Boolean = runCatching {
        val brand = "${Build.MANUFACTURER} ${Build.BRAND} ${Build.DISPLAY}".lowercase(Locale.ROOT)
        brand.contains("xiaomi") || brand.contains("redmi") || brand.contains("poco") ||
            miuiVersion() != null
    }.getOrDefault(false)

    /** 读 `ro.miui.ui.version.name`；非 MIUI 取不到，按 null 处理。 */
    private fun miuiVersion(): String? = runCatching {
        val cls = Class.forName("android.os.SystemProperties")
        val get = cls.getMethod("get", String::class.java)
        (get.invoke(null, "ro.miui.ui.version.name") as? String)?.takeIf { it.isNotBlank() }
    }.getOrNull()

    /**
     * ROM 私有的「后台弹出界面」开关落点。
     *
     * 走 MIUI 的权限编辑页（`miui.intent.action.APP_PERM_EDITOR`），这一页同时列出
     * 悬浮窗与后台弹出界面，用户在同页就能把两道门都打开；ROM 上解析不到时回退到
     * 悬浮窗设置页/应用详情页，不让用户点了没反应。
     */
    fun backgroundStartIntent(ctx: Context): Intent {
        val editor = Intent("miui.intent.action.APP_PERM_EDITOR").apply {
            setClassName(
                "com.miui.securitycenter",
                "com.miui.permcenter.permissions.PermissionsEditorActivity",
            )
            putExtra("extra_pkgname", ctx.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val resolvable = runCatching { ctx.packageManager.resolveActivity(editor, 0) }.getOrNull() != null
        return if (resolvable) editor else settingsIntent(ctx)
    }

    /** 通知动作用：把用户送到「后台弹出界面」开关所在页。 */
    fun backgroundStartPendingIntent(ctx: Context, requestCode: Int = REQUEST_CODE_BACKGROUND_START): PendingIntent =
        PendingIntent.getActivity(
            ctx,
            requestCode,
            backgroundStartIntent(ctx),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /** 说明页与通知统一用这一句描述小米系 ROM 的额外要求。 */
    fun romHint(): String =
        "HyperOS/MIUI 还要再允许一次「后台弹出界面」（应用信息 → 权限管理），否则自动弹页补写会被系统拦下。"

    /**
     * 读任意 MIUI 私有 appop 是否放行：true = 允许，false = 拒绝，null = 读不到 / 非小米系。
     *
     * 为什么用反射：MIUI 私有 op 没有 AOSP 符号名（appops 打印成 `MIUIOP(100xx)`），字符串
     * `MIUIOP(10021)` 也过不了 `AppOpsManager.strOpToOp`（实测 `appops get … 'MIUIOP(10021)'`
     * 报 Unknown operation string），只能试隐藏的 `checkOpNoThrow(int, int, String)`；
     * 被 hidden-API 策略拦住或 ROM 改了实现时返回 null，调用方按「未知」处理。
     *
     * 已用到的 op：`10021` =「后台弹出界面」；`10020` =「锁屏显示」（缺它时锁屏启动被
     * `MIUILOG- Permission Denied Activity KeyguardLocked` 拦下，实测 16:26）。
     */
    fun miuiOpAllowed(ctx: Context, op: Int): Boolean? {
        if (!isMiuiFamily()) return null
        return runCatching {
            val aom = ctx.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
            val m = AppOpsManager::class.java.getMethod(
                "checkOpNoThrow",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                String::class.java,
            )
            val mode = m.invoke(aom, op, Process.myUid(), ctx.packageName) as Int
            mode == AppOpsManager.MODE_ALLOWED
        }.getOrNull()
    }

    /** 小米系「后台弹出界面」（MIUIOP 10021）是否放行；true/false，读不到或非小米返回 null。 */
    fun backgroundStartAllowed(ctx: Context): Boolean? = miuiOpAllowed(ctx, 10021)
}
