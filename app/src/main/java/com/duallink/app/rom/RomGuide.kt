package com.duallink.app.rom

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/**
 * 国产 ROM 的省电/自启动引导（方案 §7.2 的第 ④ 层保活）。
 *
 * 为什么必须有这一层：FGS 能把进程优先级提到 oom_score_adj=200，但打不过厂商的
 * 系统级冻结（HyperOS 的「省电策略」、ColorOS 的「智能耗电保护」直接冻结进程）。
 * App 没法自己绕过，只能「检测 + 给可执行指引」。
 *
 * 原则：
 * 1. **能跳就跳**，跳不过去就给图文步骤（很多 ROM 的 Activity 名会随版本变）
 * 2. 引导必须放在首次配对流程里，而不是等用户发现收不到通知才排查（Vortex 的教训）
 */
object RomGuide {

    enum class Rom(val label: String) {
        HYPER_OS("小米 HyperOS / MIUI"),
        COLOR_OS("OPPO / 一加 / realme（ColorOS）"),
        HARMONY("华为 / 荣耀"),
        ORIGIN_OS("vivo / iQOO（OriginOS）"),
        ONE_UI("三星（One UI）"),
        AOSP("原生 Android")
    }

    data class Guide(
        val rom: Rom,
        val steps: List<String>,
        val intents: List<Intent>,
    )

    /**
     * 品牌判定用「包名存在性」而不是只靠 Build.MANUFACTURER ——
     * 实测备用机是刷了 ColorOS 的小米硬件，Build.MANUFACTURER 报的是 OnePlus，
     * 但真正决定省电策略的是**实际装着的安全中心/管家 App**。
     */
    fun detect(ctx: Context): Guide {
        val pm = ctx.packageManager
        fun has(pkg: String) = runCatching {
            pm.getPackageInfo(pkg, 0)
        }.isSuccess

        return when {
            has("com.miui.securitycenter") || Build.MANUFACTURER.equals("Xiaomi", true) -> Guide(
                Rom.HYPER_OS,
                listOf(
                    "设置 → 应用设置 → 应用管理 → DualLink → 省电策略 → 选「无限制」",
                    "设置 → 应用设置 → 应用管理 → DualLink → 自启动 → 打开",
                    "最近任务里把 DualLink 卡片下拉加锁（防止一键清理带走）",
                ),
                listOf(
                    Intent().setComponent(
                        ComponentName(
                            "com.miui.securitycenter",
                            "com.miui.permcenter.autostart.AutoStartManagementActivity"
                        )
                    ),
                    appDetail(ctx),
                )
            )

            has("com.oplus.safecenter") || has("com.coloros.safecenter") ||
                Build.MANUFACTURER.equals("OPPO", true) ||
                Build.MANUFACTURER.equals("OnePlus", true) -> Guide(
                Rom.COLOR_OS,
                listOf(
                    "设置 → 应用管理 → DualLink → 耗电管理 → 选「完全允许后台行为」",
                    "设置 → 电池 → 更多设置 → 睡眠待机优化 → 关闭",
                    "最近任务里给 DualLink 加锁",
                ),
                listOf(
                    // ColorOS 15+ 把「自启动」并进了「耗电管理 → 完全允许后台行为」，
                    // 老的 StartupAppListActivity 在实测机（ColorOS 17 / marble）上已不存在；
                    // 而真正的 PowerControlActivity 被 oplus.permission.OPLUS_COMPONENT_SAFE
                    // 保护，第三方 App 直接 startActivity 会抛 SecurityException。
                    // 所以这里只能退到「应用详情页」——用户再从那里点「耗电管理」。
                    Intent().setComponent(
                        ComponentName(
                            "com.oplus.safecenter",
                            "com.oplus.safecenter.permission.startup.StartupAppListActivity"
                        )
                    ),
                    Intent().setComponent(
                        ComponentName(
                            "com.coloros.safecenter",
                            "com.coloros.safecenter.permission.startup.StartupAppListActivity"
                        )
                    ),
                    appDetail(ctx),
                )
            )

            has("com.huawei.systemmanager") || Build.MANUFACTURER.equals("HUAWEI", true) -> Guide(
                Rom.HARMONY,
                listOf(
                    "设置 → 应用和服务 → 应用启动管理 → DualLink → 改为「手动管理」",
                    "把「自启动」「关联启动」「后台活动」三项全部打开",
                    "设置 → 电池 → 更多电池设置 → 关闭「休眠时始终保持网络连接」以外无需改动",
                ),
                listOf(
                    Intent().setComponent(
                        ComponentName(
                            "com.huawei.systemmanager",
                            "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
                        )
                    ),
                    appDetail(ctx),
                )
            )

            has("com.vivo.permissionmanager") || Build.MANUFACTURER.equals("vivo", true) -> Guide(
                Rom.ORIGIN_OS,
                listOf(
                    "设置 → 电池 → 后台耗电管理 → DualLink → 允许后台高耗电",
                    "i管家 → 应用管理 → 权限管理 → 自启动 → 打开 DualLink",
                ),
                listOf(
                    Intent().setComponent(
                        ComponentName(
                            "com.vivo.permissionmanager",
                            "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"
                        )
                    ),
                    appDetail(ctx),
                )
            )

            has("com.samsung.android.lool") || Build.MANUFACTURER.equals("samsung", true) -> Guide(
                Rom.ONE_UI,
                listOf(
                    "设置 → 电池 → 后台使用限制 → 从「休眠应用」列表里排除 DualLink",
                    "设置 → 电池 → 关闭「自适应电池」对 DualLink 的限制",
                ),
                listOf(appDetail(ctx))
            )

            else -> Guide(
                Rom.AOSP,
                listOf(
                    "设置 → 电池 → 电池优化 → 找到 DualLink → 选「不优化」",
                ),
                listOf(appDetail(ctx), Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            )
        }
    }

    /** 是否已被排除在 Doze 电池优化之外（标准 API，所有 ROM 通用）。 */
    fun isBatteryOptimizationIgnored(ctx: Context): Boolean {
        val pm = ctx.getSystemService(PowerManager::class.java) ?: return false
        return pm.isIgnoringBatteryOptimizations(ctx.packageName)
    }

    /**
     * 弹出系统「允许忽略电池优化」对话框（标准路径，比跳设置页更省事）。
     *
     * 实测差异：
     * - AOSP / ColorOS：正常弹「要允许应用一直在后台运行吗？」，选允许后
     *   `dumpsys deviceidle whitelist` 立刻出现 `user,<pkg>,<uid>`。
     * - HyperOS / MIUI：系统把这个 intent **拦截**成「电量详情 → 省电策略」页，
     *   用户手动选「无限制」同样会进 deviceidle 白名单。效果等价，只是没有确认弹窗。
     * - 已经在白名单里时：各 ROM 都是静默 no-op（Activity 起完立即结束），不是 bug。
     */
    fun requestIgnoreBatteryOptimization(ctx: Context): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
            .setData(Uri.parse("package:${ctx.packageName}"))

    private fun appDetail(ctx: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.parse("package:${ctx.packageName}"))
}
