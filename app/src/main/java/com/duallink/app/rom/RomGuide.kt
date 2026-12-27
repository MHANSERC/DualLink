package com.duallink.app.rom

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import com.duallink.app.media.WakeAlert

/**
 * 国产 ROM 的省电 / 自启动 / 后台管理引导（方案 §7.2 第 ④ 层保活）。
 *
 * 为什么必须有这一层：FGS 能把进程优先级提到 oom_score_adj=200，但打不过厂商的
 * 系统级冻结（HyperOS 的「省电策略」、ColorOS 的「智能耗电保护」会直接冻结进程）。
 * App 没法自己绕过，只能「检测 + 给可执行指引」。
 *
 * 兼容层设计（v1.1：从「两家实测机型」扩到「多厂商可分发」）：
 *
 * 1. **识别改用加权打分，不再用 if-else 顺序匹配**。
 *    证据强弱：系统串 Build.DISPLAY（3 分）> 厂商安全中心包存在（2 分）> 厂商字段（1 分）。
 *    原因：实测备用机是小米硬件刷 ColorOS 移植包，`com.miui.securitycenter` 这类包
 *    会残留，`MANUFACTURER` 又常被伪装成 OnePlus。任何单向判据都会在这类机器上翻车，
 *    只有投票取最高分才稳。
 *
 * 2. **深链一律候选列表 + 逐个 try/catch**。国产 ROM 的 Activity 名逐版本变，
 *    猜错只能是「打不开」，绝不能崩。
 *
 * 3. **识别异常回退通用引导**，兼容逻辑不允许成为故障源。
 *
 * 4. 步骤文案同时覆盖「后台存活」和「通知可达」——Flyme / OriginOS 都有独立通知管理
 *    开关，只做省电不做通知，照样收不到镜像。
 */
object RomGuide {

    enum class Rom(val label: String, val short: String) {
        HYPER_OS("小米 HyperOS / MIUI", "HyperOS"),
        COLOR_OS("OPPO / 一加 / realme（ColorOS）", "ColorOS"),
        HARMONY("华为（HarmonyOS / EMUI）", "HarmonyOS"),
        MAGIC_OS("荣耀（MagicOS）", "MagicOS"),
        ORIGIN_OS("vivo / iQOO（OriginOS）", "OriginOS"),
        FLYME("魅族（Flyme）", "Flyme"),
        ONE_UI("三星（One UI）", "One UI"),
        MYUI("联想摩托罗拉（myui / My UX）", "myui"),
        REDMAGIC("红魔（RedMagic OS）", "RedMagic"),
        NUBIA("努比亚 / 中兴（MyOS）", "MyOS"),
        AOSP("原生 Android", "AOSP"),
    }

    data class Guide(
        val rom: Rom,
        val steps: List<String>,
        val intents: List<Intent>,
        /** 识别依据，直接展示在兼容性自检里，方便外部测试者回报「为什么识别成这个」 */
        val evidence: String = "",
    )

    fun detect(ctx: Context): Guide =
        runCatching { detectInner(ctx) }
            .getOrElse { aosp(ctx, "识别异常 ${it.javaClass.simpleName}，已回退通用引导") }

    private class Cand {
        var score = 0
        val why = mutableListOf<String>()
        fun hit(points: Int, reason: String) {
            score += points
            why += reason
        }
    }

    private fun detectInner(ctx: Context): Guide {
        val pm = ctx.packageManager
        val display = (Build.DISPLAY ?: "").uppercase()
        val manu = (Build.MANUFACTURER ?: "").lowercase()
        val brand = (Build.BRAND ?: "").lowercase()

        fun has(pkg: String) = runCatching { pm.getPackageInfo(pkg, 0) }.isSuccess
        fun vendor(vararg names: String) = names.any { manu == it || brand == it }

        val cands = linkedMapOf<Rom, Cand>()
        fun c(rom: Rom) = cands.getOrPut(rom) { Cand() }

        // ① 系统串（3 分）：最贴近「实际跑的是哪家 ROM」
        if (display.contains("FLYME")) c(Rom.FLYME).hit(3, "系统串含 Flyme")
        if (display.contains("ORIGIN")) c(Rom.ORIGIN_OS).hit(3, "系统串含 OriginOS")
        if (display.contains("FUNTOUCH")) c(Rom.ORIGIN_OS).hit(3, "系统串含 Funtouch")
        if (display.contains("HYPEROS") || display.contains("MIUI")) c(Rom.HYPER_OS).hit(3, "系统串含 HyperOS/MIUI")
        if (display.contains("COLOROS") || display.contains("OPLUS")) c(Rom.COLOR_OS).hit(3, "系统串含 ColorOS")
        if (display.contains("MAGIC")) c(Rom.MAGIC_OS).hit(3, "系统串含 MagicOS")
        if (display.contains("HARMONY") || display.contains("EMUI")) {
            c(Rom.HARMONY).hit(3, "系统串含 HarmonyOS/EMUI")
        }
        if (display.contains("SAMSUNG") || display.contains("ONEUI")) c(Rom.ONE_UI).hit(3, "系统串含 OneUI")
        // 摩托罗拉国行 myui / 联想 ZUI 系（moto 海外 My UX 的系统串通常不含 MyUX，靠厂商字段与手机管家兜底）
        if (display.contains("MYUI") || display.contains("ZUI")) c(Rom.MYUI).hit(3, "系统串含 myui/ZUI")
        // 红魔 / 努比亚 / 中兴同属中兴系：红魔系统串先判，避免 RedMagic OS 同时含 MyOS 字样时并列
        val looksRedMagic = display.contains("REDMAGIC") || display.contains("RED MAGIC") || vendor("redmagic")
        if (looksRedMagic) c(Rom.REDMAGIC).hit(3, "系统串/厂商含 RedMagic")
        if (display.contains("MYOS") || display.contains("NUBIA") || display.contains("MIFAVOR")) {
            c(Rom.NUBIA).hit(3, "系统串含 MyOS/NUBIA/MIFAVOR")
        }

        // ② 厂商安全中心包（2 分）：强证据，但刷机/移植会互相残留，不能独占判定
        if (has("com.meizu.safe")) c(Rom.FLYME).hit(2, "com.meizu.safe")
        if (has("com.vivo.permissionmanager")) c(Rom.ORIGIN_OS).hit(2, "com.vivo.permissionmanager")
        if (has("com.iqoo.secure")) c(Rom.ORIGIN_OS).hit(2, "com.iqoo.secure")
        if (has("com.oplus.safecenter")) c(Rom.COLOR_OS).hit(2, "com.oplus.safecenter")
        if (has("com.coloros.safecenter")) c(Rom.COLOR_OS).hit(2, "com.coloros.safecenter")
        if (has("com.miui.securitycenter")) c(Rom.HYPER_OS).hit(2, "com.miui.securitycenter")
        if (has("com.huawei.systemmanager")) c(Rom.HARMONY).hit(2, "com.huawei.systemmanager")
        if (has("com.hihonor.systemmanager")) c(Rom.MAGIC_OS).hit(2, "com.hihonor.systemmanager")
        if (has("com.hihonor.android.launcher")) c(Rom.MAGIC_OS).hit(1, "com.hihonor.android.launcher")
        if (has("com.samsung.android.lool")) c(Rom.ONE_UI).hit(2, "com.samsung.android.lool")
        // 国行 myui 的「手机管家」（Device shield / PrcSecurityCenter），权限管理、后台运行、应用自启都绑在它上面；
        // 海外 My UX 固件没有这个包，所以只能作 2 分证据，不能独占判定。
        if (has("com.motorola.deviceguard")) c(Rom.MYUI).hit(2, "com.motorola.deviceguard")
        // 中兴系手机管家（努比亚安全中心）：红魔与努比亚都可能带，按系统串/厂商归到对应 ROM
        if (has("cn.nubia.security2")) {
            if (looksRedMagic) c(Rom.REDMAGIC).hit(2, "cn.nubia.security2")
            else c(Rom.NUBIA).hit(2, "cn.nubia.security2")
        }

        // ③ 厂商字段（1 分）：会被刷机改写/伪装，只作兜底
        if (vendor("meizu")) c(Rom.FLYME).hit(1, "厂商=$manu")
        if (vendor("vivo", "iqoo")) c(Rom.ORIGIN_OS).hit(1, "厂商=$manu")
        if (vendor("oppo", "oneplus", "realme")) c(Rom.COLOR_OS).hit(1, "厂商=$manu")
        if (vendor("xiaomi", "redmi", "poco")) c(Rom.HYPER_OS).hit(1, "厂商=$manu")
        if (vendor("honor")) c(Rom.MAGIC_OS).hit(1, "厂商=$manu")
        if (vendor("huawei")) c(Rom.HARMONY).hit(1, "厂商=$manu")
        if (vendor("samsung")) c(Rom.ONE_UI).hit(1, "厂商=$manu")
        if (vendor("motorola", "lenovo", "zuk")) c(Rom.MYUI).hit(1, "厂商=$manu")
        if (vendor("redmagic")) c(Rom.REDMAGIC).hit(1, "厂商=$manu")
        if (vendor("nubia", "zte")) c(Rom.NUBIA).hit(1, "厂商=$manu")

        val fieldLine = "厂商=$manu/品牌=$brand，系统串=" + (Build.DISPLAY ?: "?")
        val best = cands.entries.maxByOrNull { it.value.score }
        if (best == null || best.value.score <= 0) {
            return aosp(ctx, "$fieldLine；未命中任何厂商特征")
        }
        val evidence = best.value.why.joinToString(" + ") + "（${best.value.score} 分）；$fieldLine"
        return guideOf(ctx, best.key, evidence)
    }

    private fun guideOf(ctx: Context, rom: Rom, evidence: String): Guide = when (rom) {
        Rom.FLYME -> Guide(
            rom = rom,
            steps = listOf(
                "手机管家 → 权限管理 → 自启动 → 允许 DualLink 自启动（Flyme 10+ 也可能在 设置 → 应用 → 权限管理）",
                "设置 → 应用管理 → DualLink → 耗电管理 → 允许后台运行 / 允许后台高耗电",
                "设置 → 通知和状态栏 → 通知管理 → DualLink → 允许通知、允许横幅",
                "最近任务卡片下拉锁定 DualLink，避免一键清理带走",
            ),
            intents = listOf(
                comp("com.meizu.safe", "com.meizu.safe.permission.PermissionMainActivity"),
                comp("com.meizu.safe", "com.meizu.safe.permission.SysPermissionSetActivity"),
                comp("com.meizu.safe", "com.meizu.safe.security.SafeMainActivity"),
                comp("com.meizu.safe", "com.meizu.safe.power.PowerActivity"),
                comp("com.meizu.safe", "com.meizu.safe.power.PowerMainActivity"),
                appDetail(ctx),
                ignoreBatteryPage(),
            ),
            evidence = evidence,
        )

        Rom.ORIGIN_OS -> Guide(
            rom = rom,
            steps = listOf(
                "设置 → 电池 → 后台耗电管理 → DualLink → 允许后台高耗电",
                "i管家 → 应用管理 → 自启动 → 打开 DualLink 的自启动",
                "i管家 → 应用管理 → DualLink → 后台弹窗 / 关联启动 建议一并允许",
                "设置 → 通知与状态栏 → DualLink → 允许通知（OriginOS 默认会折叠第三方通知）",
                "最近任务下拉锁定 DualLink",
            ),
            intents = listOf(
                comp("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
                comp("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.PurviewTabActivity"),
                comp("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.WhiteListActivity"),
                comp("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
                comp("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"),
                comp("com.iqoo.secure", "com.iqoo.secure.MainActivity"),
                appDetail(ctx),
                ignoreBatteryPage(),
            ),
            evidence = evidence,
        )

        Rom.HYPER_OS -> Guide(
            rom = rom,
            steps = listOf(
                "设置 → 应用设置 → 应用管理 → DualLink → 省电策略 → 选「无限制」",
                "设置 → 应用设置 → 应用管理 → DualLink → 自启动 → 打开",
                "最近任务里把 DualLink 卡片下拉加锁（防止一键清理带走）",
            ),
            intents = listOf(
                comp("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
                comp("com.miui.securitycenter", "com.miui.powercenter.PowerSettings"),
                appDetail(ctx),
                ignoreBatteryPage(),
            ),
            evidence = evidence,
        )

        Rom.COLOR_OS -> Guide(
            rom = rom,
            steps = listOf(
                "设置 → 应用管理 → DualLink → 耗电管理 → 选「完全允许后台行为」",
                "设置 → 电池 → 更多设置 → 睡眠待机优化 → 关闭",
                "最近任务里给 DualLink 加锁",
            ),
            intents = listOf(
                // ColorOS 15+ 把「自启动」并进了耗电管理；真正的 PowerControlActivity 受
                // OPLUS_COMPONENT_SAFE 保护，第三方直启会抛 SecurityException。候选全试一遍后
                // 必然落到「应用详情页」，属预期。
                comp("com.oplus.safecenter", "com.oplus.safecenter.permission.startup.StartupAppListActivity"),
                comp("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
                comp("com.oplus.safecenter", "com.oplus.safecenter.startupapp.StartupAppListActivity"),
                appDetail(ctx),
                ignoreBatteryPage(),
            ),
            evidence = evidence,
        )

        Rom.HARMONY -> Guide(
            rom = rom,
            steps = listOf(
                "设置 → 应用和服务 → 应用启动管理 → DualLink → 改为「手动管理」",
                "把「自启动」「关联启动」「后台活动」三项全部打开",
                "设置 → 电池 → 更多电池设置 → 关闭「休眠时始终保持网络连接」的省电限制",
                "设置 → 通知和状态栏 → DualLink → 允许通知",
            ),
            intents = listOf(
                comp("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
                comp("com.huawei.systemmanager", "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity"),
                appDetail(ctx),
                ignoreBatteryPage(),
            ),
            evidence = evidence,
        )

        Rom.MAGIC_OS -> Guide(
            rom = rom,
            steps = listOf(
                "设置 → 应用 → 应用启动管理 → DualLink → 关闭「自动管理」，手动打开「自启动」「关联启动」「后台活动」",
                "设置 → 电池 → 更多电池设置 → 关闭「休眠时始终保持网络连接」的省电限制",
                "设置 → 电池 → 耗电排行 → DualLink → 允许后台活动",
                "设置 → 通知和状态栏 → DualLink → 允许通知、横幅、锁屏显示",
                "最近任务里下拉 DualLink 卡片加锁，避免一键清理时被结束",
            ),
            intents = listOf(
                comp("com.hihonor.systemmanager", "com.hihonor.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
                comp("com.hihonor.systemmanager", "com.hihonor.systemmanager.appcontrol.activity.StartupAppControlActivity"),
                comp("com.hihonor.systemmanager", "com.hihonor.systemmanager.optimize.process.ProtectActivity"),
                appDetail(ctx),
                ignoreBatteryPage(),
            ),
            evidence = evidence,
        )

        Rom.ONE_UI -> Guide(
            rom = rom,
            steps = listOf(
                "设置 → 电池 → 后台使用限制 → 「休眠应用」里确认 DualLink 未被加入",
                "设置 → 电池 → 后台使用限制 → 关闭「将未使用的应用置于休眠」",
                "设置 → 电池 → 关闭「自适应电池」（会按使用习惯限制后台）",
                "设置 → 电池 → 更多电池设置 → 关闭「省电模式」",
                "设置 → 通知 → DualLink → 允许通知、横幅、锁屏",
                "设备维护（Device care）→ 电池 → 关闭「自动优化」，避免自动清理后台",
            ),
            intents = listOf(
                comp("com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity"),
                comp("com.samsung.android.lool", "com.samsung.android.sm.ui.devicecare.DeviceCareActivity"),
                comp("com.samsung.android.sm", "com.samsung.android.sm.ui.battery.BatteryActivity"),
                appDetail(ctx),
                ignoreBatteryPage(),
            ),
            evidence = evidence,
        )

        Rom.MYUI -> Guide(
            rom = rom,
            steps = listOf(
                "手机管家 → 实用工具 → 后台运行 → DualLink → 选「允许后台运行」（旧版：后台运行智能 → 选「允许」，别留「智能」）",
                "手机管家 → 实用工具 → 应用自启 → DualLink → 点亮「允许」（个别版本在 设置 → 应用 → 应用权限 → 应用自启）",
                "设置 → 应用 → 应用管理 → DualLink → 应用的电池用量 → 开启「允许后台使用」；或 设置 → 电池 → 应用待机优化 → 关闭「应用已优化」（待机休眠优化选「无优化」）",
                "设置 → 电池 → 应用启动管理（新版为「管理后台应用」）→ 应用自动启动 / 应用程序二次启动（或后台运行方式选「始终允许」）→ 允许 DualLink",
                "设置 → 通知 → 应用通知 → 显示所有应用 → DualLink → 允许通知、锁屏通知",
                "多任务界面长按 DualLink 卡片或图标 → 锁定，避免一键清理带走",
            ),
            intents = listOf(
                // 手机管家的具体 Activity 名逐版本变化，只知道包名；用 launcher 入口启动主页再进「实用工具」最稳
                launchable("com.motorola.deviceguard"),
                appDetail(ctx),
                ignoreBatteryPage(),
            ),
            evidence = evidence,
        )

        Rom.REDMAGIC, Rom.NUBIA -> Guide(
            rom = rom,
            steps = listOf(
                "设置 → 应用 → 应用管理 → DualLink → 电池用量 / 耗电管理 → 电池优化 → 后台运行选「允许」（红魔 / 努比亚约 90 秒就会冻结后台进程，这一步最关键）",
                "同一页把「自启动」也选「允许」，别留「自动」（更新 / 重启后容易被系统拦）",
                "手机管家 → 权限管理 → 自启动管理 → 允许 DualLink 自启动",
                "手机管家 → 电量节省 → 应用省电管理 → DualLink → 选「不管控」，并开启「后台清理保护」",
                "设置 → 通知中心 → 通知管理 → DualLink → 允许通知、锁屏显示（重要程度建议「紧急」）",
                "最近任务里下拉锁定 DualLink 卡片，避免一键清理带走",
            ),
            intents = listOf(
                // 手机管家的具体 Activity 名未知，用桌面包名入口进主页再手动进「自启动管理 / 应用省电管理」
                launchable("cn.nubia.security2"),
                appDetail(ctx),
                ignoreBatteryPage(),
            ),
            evidence = evidence,
        )

        Rom.AOSP -> aosp(ctx, evidence)
    }

    /** 按包名启动其桌面入口 Activity（用于只知道包名、不知道内部 Activity 名的厂商管家）。 */
    private fun launchable(pkg: String): Intent =
        Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setPackage(pkg)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun aosp(ctx: Context, note: String) = Guide(
        rom = Rom.AOSP,
        steps = listOf(
            "设置 → 电池 → 电池优化 → 找到 DualLink → 选「不优化」",
            "设置 → 通知 → DualLink → 允许通知",
        ),
        intents = listOf(
            appDetail(ctx),
            ignoreBatteryPage(),
        ),
        evidence = note,
    )

    /**
     * 依次尝试厂商设置页候选，返回 null 表示成功，否则返回给用户看的原因。
     *
     * 刻意**不做** resolveActivity 预判：Android 11+ 的包可见性会把「存在但不可见」的
     * 组件判成 null，而显式 ComponentName 启动往往反而成功。直接 try 更接近真实。
     */
    fun openBestSettings(ctx: Context, guide: Guide): String? {
        for (intent in guide.intents) {
            if (runCatching { ctx.startActivity(intent) }.isSuccess) return null
        }
        return "没找到该 ROM 的设置页，请按上面的步骤手动操作"
    }

    /**
     * 「唤醒对端音乐软件」的权限指引（2026-12-27）：按本机识别到的 ROM 给出要开的开关与跳转候选。
     *
     * 为什么按 ROM 给：唤醒涉及三类权限，标准项所有 ROM 通用（「显示在其他应用的上层」= AOSP 后台启动豁免、
     * 「全屏通知」= Android 14+ 全屏通知权限），但国产 ROM 大多在此之上加了自家私有开关，
     * 名字与位置各不相同（小米系「后台弹出界面 / 锁屏显示」已实测；vivo / 华为 / 荣耀 / 魅族等叫
     * 「后台弹出界面 / 关联启动 / 锁屏显示 / 悬浮窗」且菜单路径随版本变）。
     * 这里只做「识别 + 文案 + 跳转候选」，不假设任何私有开关一定存在（文案带「如有」）。
     */
    fun wakeGuide(ctx: Context): Guide {
        val base = detect(ctx)
        val steps: List<String> = when (base.rom) {
            Rom.HYPER_OS -> listOf(
                "设置 → 应用设置 → 应用管理 → DualLink → 权限管理：允许「显示在其他应用的上层」「后台弹出界面」「锁屏显示」",
                "设置 → 通知管理 → DualLink：允许「悬浮通知」「锁屏通知」",
                "应用信息 → 省电策略 → 无限制（避免后台被冻结；不影响唤醒权限）",
            )
            Rom.COLOR_OS -> listOf(
                "设置 → 应用 → 应用管理 → DualLink → 权限管理：允许「悬浮窗」「锁屏显示」「后台弹出界面」（不同版本叫法/有无略有差异）",
                "应用信息 → 耗电管理：允许后台行为 / 自启动 / 关联启动",
                "通知管理 → DualLink：允许通知、锁屏通知、横幅",
            )
            Rom.ORIGIN_OS -> listOf(
                "i管家 → 应用管理 → 权限管理：允许 DualLink「悬浮窗」「后台弹出界面」「自启动」「关联启动」（如有）",
                "i管家 → 应用管理 → 自启动 / 后台弹窗：允许 DualLink",
                "设置 → 电池 → 后台耗电管理 → DualLink → 允许后台高耗电",
                "设置 → 通知与状态栏 → DualLink：允许通知、锁屏通知、横幅",
            )
            Rom.HARMONY -> listOf(
                "设置 → 应用和服务 → 应用启动管理 → DualLink → 关闭「自动管理」，手动打开「自启动」「关联启动」「后台活动」",
                "设置 → 应用和服务 → 应用管理 → DualLink → 权限：允许「悬浮窗」「后台弹出界面」（如有）",
                "设置 → 通知和状态栏 → DualLink：允许通知、锁屏通知、横幅",
            )
            Rom.MAGIC_OS -> listOf(
                "设置 → 应用 → 应用启动管理 → DualLink → 关闭「自动管理」，手动打开「自启动」「关联启动」「后台活动」",
                "设置 → 应用 → 应用管理 → DualLink → 权限：允许「悬浮窗」「后台弹出界面」（如有）",
                "设置 → 通知和状态栏 → DualLink：允许通知、锁屏通知、横幅",
            )
            Rom.FLYME -> listOf(
                "手机管家 → 权限管理 → DualLink：允许「悬浮窗」「后台弹出界面」「自启动」「关联启动」（如有）",
                "手机管家 → 权限管理 → 后台管理：允许后台运行",
                "设置 → 通知和状态栏 → DualLink：允许通知、锁屏通知、横幅",
            )
            Rom.ONE_UI -> listOf(
                "设置 → 应用程序 → DualLink → 权限：允许「显示在其他应用上层」",
                "设置 → 应用程序 → 特殊访问 → 全屏通知 → 允许 DualLink（Android 14+）",
                "设置 → 通知 → 应用通知 → DualLink：允许通知、锁屏通知",
                "设置 → 电池 → 后台使用限制：确认 DualLink 未被休眠",
            )
            Rom.MYUI -> listOf(
                "手机管家 → 实用工具 → 后台运行 / 应用自启：允许 DualLink",
                "手机管家 → 权限管理：允许「悬浮窗」「后台弹出界面」（如有）",
                "设置 → 通知 → 应用通知 → DualLink：允许通知、锁屏通知",
            )
            Rom.REDMAGIC, Rom.NUBIA -> listOf(
                "手机管家 → 权限管理：允许 DualLink「自启动」「悬浮窗」「后台弹出界面」「锁屏显示」（如有）",
                "设置 → 应用 → DualLink → 电池用量：允许后台运行",
                "设置 → 通知中心 → 通知管理 → DualLink：允许通知、锁屏通知",
            )
            Rom.AOSP -> listOf(
                "设置 → 应用 → DualLink → 权限：允许「显示在其他应用上层」",
                "设置 → 应用 → 特殊应用权限 → 全屏通知 → 允许 DualLink（Android 14+）",
                "设置 → 通知 → DualLink：允许通知",
            )
        }
        val stepsAll = steps + "以上两项——「显示在其他应用的上层」「全屏通知」——所有 ROM 通用；其余叫法因系统版本而异，找不到就跳过。"
        val intents = buildList {
            if (base.rom == Rom.HYPER_OS) add(OverlayAccess.backgroundStartIntent(ctx))
            add(OverlayAccess.settingsIntent(ctx))
            add(WakeAlert.settingsIntent(ctx))
            addAll(base.intents)
        }
        return Guide(rom = base.rom, steps = stepsAll, intents = intents, evidence = base.evidence)
    }

    /** 是否已被排除在 Doze 电池优化之外（标准 API，所有 ROM 通用）。 */
    fun isBatteryOptimizationIgnored(ctx: Context): Boolean {
        val pm = ctx.getSystemService(PowerManager::class.java) ?: return false
        return runCatching { pm.isIgnoringBatteryOptimizations(ctx.packageName) }.getOrDefault(false)
    }

    /**
     * 弹出系统「允许忽略电池优化」对话框（标准路径，比跳设置页更省事）。
     *
     * 实测差异：
     * - AOSP / ColorOS：正常弹确认框，允许后 deviceidle 白名单立刻出现 user,<pkg>,<uid>。
     * - HyperOS / MIUI：系统把这个 intent 改写成「电量详情 → 省电策略」页，用户手动选
     *   「无限制」效果等价，不是故障。
     * - Flyme / OriginOS：部分版本同样改写为自家省电页，属预期行为。
     * - 已在白名单时：各 ROM 都是静默 no-op。
     */
    fun requestIgnoreBatteryOptimization(ctx: Context): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
            .setData(Uri.parse("package:${ctx.packageName}"))

    private fun ignoreBatteryPage(): Intent =
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)

    private fun comp(pkg: String, cls: String): Intent =
        Intent().setComponent(ComponentName(pkg, cls))

    private fun appDetail(ctx: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.parse("package:${ctx.packageName}"))
}
