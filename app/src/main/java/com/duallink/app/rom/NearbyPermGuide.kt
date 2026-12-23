package com.duallink.app.rom

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

/**
 * 「附近的设备」权限（Android 12+ 的 BLUETOOTH_SCAN / BLUETOOTH_CONNECT 运行时权限）
 * 在各 ROM 上的设置入口。
 *
 * 只读 RomGuide.Rom 与 RomGuide.detect()，不改动 RomGuide.kt。
 */
object NearbyPermGuide {

    /** 各 ROM 上「附近的设备」权限的手动路径文案。 */
    fun path(rom: RomGuide.Rom): String = when (rom) {
        RomGuide.Rom.HYPER_OS -> "设置 → 应用设置 → 应用管理 → DualLink → 权限 → 附近的设备"
        RomGuide.Rom.COLOR_OS -> "设置 → 应用管理 → 应用权限管理 → DualLink → 附近设备"
        RomGuide.Rom.HARMONY -> "设置 → 应用 → 应用管理 → DualLink → 权限 → 附近的设备"
        RomGuide.Rom.MAGIC_OS -> "设置 → 应用 → 权限管理 → 附近设备"
        RomGuide.Rom.ORIGIN_OS -> "设置 → 应用与权限 → 权限管理 → 附近设备"
        RomGuide.Rom.FLYME -> "设置 → 应用管理 → 权限管理 → 附近设备"
        RomGuide.Rom.ONE_UI -> "设置 → 应用程序 → DualLink → 权限 → 附近的设备"
        RomGuide.Rom.MYUI -> "设置 → 应用 → 应用管理 → DualLink → 权限 → 附近的设备"
        RomGuide.Rom.REDMAGIC, RomGuide.Rom.NUBIA ->
            "设置 → 应用 → 应用管理 → DualLink → 权限 → 附近的设备"
        RomGuide.Rom.AOSP -> "设置 → 应用 → DualLink → 权限"
    }

    /** 主页等处的短提示，可拼进按钮或说明文案。 */
    fun buttonHint(rom: RomGuide.Rom): String =
        "去「${rom.short}」的权限页手动开启（${path(rom)}）"

    /**
     * 打开本机「附近的设备」权限设置。成功返回 null，全部入口失败返回中文提示。
     * 与 RomGuide.openBestSettings 风格一致：直接 startActivity + try/catch 循环，不做 resolveActivity 预判。
     */
    fun openNearbyPermSettings(ctx: Context, rom: RomGuide.Rom): String? {
        val candidates = candidates(ctx, rom)
        var lastError = ""
        for (intent in candidates) {
            val result = runCatching { ctx.startActivity(intent) }
            if (result.isSuccess) return null
            lastError = result.exceptionOrNull()?.javaClass?.simpleName ?: "未知错误"
        }
        return "无法自动打开权限设置（已尝试 ${candidates.size} 个入口，最后错误 $lastError），" +
            "请手动进入：${path(rom)}"
    }

    private fun candidates(ctx: Context, rom: RomGuide.Rom): List<Intent> {
        val list = ArrayList<Intent>(12)

        // 实测（HyperOS 2605EPN8EC / Android 17）：外部拉起厂商权限编辑器（如 MIUI PermissionsEditorActivity）
        // 不会抛异常，但页面会被系统直接 finish，用户看不到任何跳转；应用详情页一定能打开，
        // 里面就有「权限 → 附近的设备」入口。所以应用详情页排第一位，厂商深链作为补充尝试。
        list += appDetail(ctx)

        when (rom) {
            RomGuide.Rom.HYPER_OS -> list += listOf(
                comp("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity"),
                comp("com.miui.securitycenter", "com.miui.permcenter.permissions.AppPermissionsEditorActivity"),
                comp("com.miui.securitycenter", "com.miui.permcenter.apppermissions.AppPermissionsActivity"),
                comp("com.miui.securitycenter", "com.miui.appmanager.ApplicationsDetailsActivity"),
                // 老 MIUI 的拼写错误类名真实存在，别「修正」它
                comp("com.miui.securitycenter", "com.miui.permcenter.MainAcitivty")
            )

            RomGuide.Rom.COLOR_OS -> list += listOf(
                comp("com.oplus.safecenter", "com.oplus.safecenter.permission.PermissionManagerActivity"),
                comp("com.oplus.safecenter", "com.oplus.safecenter.permission.app.PermissionListActivity"),
                comp("com.coloros.safecenter", "com.coloros.safecenter.permission.PermissionManagerActivity"),
                comp("com.coloros.safecenter", "com.coloros.safecenter.permission.app.PermissionListActivity"),
                comp("com.oplus.safecenter", "com.oplus.safecenter.OplusSafetyCenterActivity")
            )

            RomGuide.Rom.HARMONY -> list += listOf(
                comp("com.huawei.systemmanager", "com.huawei.permissionmanager.ui.MainActivity"),
                comp(
                    "com.huawei.systemmanager",
                    "com.huawei.permissionmanager.ui.permission.PermissionManagementActivity"
                ),
                comp(
                    "com.huawei.systemmanager",
                    "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity"
                )
            )

            RomGuide.Rom.MAGIC_OS -> list += listOf(
                comp("com.hihonor.systemmanager", "com.hihonor.systemmanager.permissionmanager.ui.MainActivity"),
                comp("com.hihonor.systemmanager", "com.hihonor.permissionmanager.ui.MainActivity"),
                comp(
                    "com.hihonor.systemmanager",
                    "com.hihonor.systemmanager.appcontrol.activity.StartupAppControlActivity"
                ),
                comp("com.huawei.systemmanager", "com.huawei.permissionmanager.ui.MainActivity")
            )

            RomGuide.Rom.ORIGIN_OS -> list += listOf(
                comp("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.PermissionManagerActivity"),
                comp("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.SoftPermissionDetailActivity"),
                comp("com.iqoo.secure", "com.iqoo.secure.ui.permission.PermissionManagerActivity"),
                comp("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity")
            )

            RomGuide.Rom.FLYME -> list += listOf(
                comp("com.meizu.safe", "com.meizu.safe.permission.PermissionMainActivity"),
                comp("com.meizu.safe", "com.meizu.safe.permission.SmartPermissionActivity"),
                comp("com.meizu.safe", "com.meizu.safe.SecurityMainActivity")
            )

            RomGuide.Rom.ONE_UI -> list += listOf(
                comp(
                    "com.samsung.android.permissioncontroller",
                    "com.android.permissioncontroller.permission.ui.ManagePermissionsActivity"
                ),
                comp(
                    "com.google.android.permissioncontroller",
                    "com.android.permissioncontroller.permission.ui.ManagePermissionsActivity"
                ),
                comp("com.samsung.android.lool", "com.samsung.android.sm.ui.appmanagement.AppManagementActivity")
            )

            // myui 把权限管理绑在「手机管家」（com.motorola.deviceguard）里，但其权限页 Activity 名未知；
            // 应用详情页已在最前，这里补系统权限控制器兜底。
            RomGuide.Rom.MYUI -> list += listOf(
                comp(
                    "com.android.permissioncontroller",
                    "com.android.permissioncontroller.permission.ui.ManagePermissionsActivity"
                ),
                comp(
                    "com.google.android.permissioncontroller",
                    "com.android.permissioncontroller.permission.ui.ManagePermissionsActivity"
                )
            )

            // 红魔 / 努比亚：权限页 Activity 名未知；应用详情页已在最前，这里补系统权限控制器兜底。
            RomGuide.Rom.REDMAGIC, RomGuide.Rom.NUBIA -> list += listOf(
                comp(
                    "com.android.permissioncontroller",
                    "com.android.permissioncontroller.permission.ui.ManagePermissionsActivity"
                ),
                comp(
                    "com.google.android.permissioncontroller",
                    "com.android.permissioncontroller.permission.ui.ManagePermissionsActivity"
                )
            )

            RomGuide.Rom.AOSP -> list += listOf(
                comp(
                    "com.android.permissioncontroller",
                    "com.android.permissioncontroller.permission.ui.ManagePermissionsActivity"
                ),
                comp(
                    "com.google.android.permissioncontroller",
                    "com.android.permissioncontroller.permission.ui.ManagePermissionsActivity"
                )
            )
        }

        // 通用权限控制器补充（失败只多一次 try，无副作用）
        list += comp(
            "com.android.permissioncontroller",
            "com.android.permissioncontroller.permission.ui.ManagePermissionsActivity"
        )
        list += comp(
            "com.google.android.permissioncontroller",
            "com.android.permissioncontroller.permission.ui.ManagePermissionsActivity"
        )
        return list
    }

    private fun comp(pkg: String, cls: String): Intent =
        Intent().setComponent(ComponentName(pkg, cls)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun appDetail(ctx: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.parse("package:${ctx.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
