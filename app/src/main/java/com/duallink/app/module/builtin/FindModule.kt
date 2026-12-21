package com.duallink.app.module.builtin

import android.content.Context
import com.duallink.app.module.Capability
import com.duallink.app.module.CapabilityDecision
import com.duallink.app.module.CapabilityGateway
import com.duallink.app.module.DualLinkModule
import com.duallink.app.module.ModuleAbout
import com.duallink.app.module.ModuleAboutSection
import com.duallink.app.module.ModuleFrameHandler
import com.duallink.app.module.ModuleHost
import com.duallink.app.module.ModuleRegistry
import com.duallink.app.module.ModuleRenderSpec
import com.duallink.app.module.ModuleSetting
import com.duallink.app.module.ModuleSettingAware
import com.duallink.app.module.ModuleSettingType
import com.duallink.app.module.ModuleSettings
import com.duallink.app.module.ModuleSwitchAware
import com.duallink.proto.Frame
import com.duallink.proto.Paths
import kotlinx.coroutines.flow.StateFlow

/**
 * 阶段四 #18：找手机（内置模块）。
 *
 * 【做什么】
 * 在 A 机上点「找手机」，B 机立即以**闹钟通道**循环强响铃 + 循环震动 + 高优先级通知，
 * 即使 B 机处于静音模式也能听到；B 机通知栏点「停止响铃」、或 A 机点「停止响铃」、
 * 或到达最长时长后自动停止。双向可用，**不受角色 / 通知镜像开关 / 通知方向影响**：
 * 只看「找手机」模块是否启用与链路是否连接。
 *
 * 【协议】
 * 收发沿用项目方案里预留的历史路径 [Paths.FIND_RING] / [Paths.FIND_STOP]（无 body），
 * 通过 [legacyPaths] 认领进模块体系；同时开放 `/m/builtin_find/ring|stop|ping`，
 * 自检帧走模块命名空间。两个历史路径在模块被停用时由注册表直接丢弃（开关真正生效）。
 *
 * 【为什么不是「外置模块」（模块化方案 §7.1）】
 * 找手机要在对端帧回调里同步完成「提音量 + 播放闹钟铃声 + 震动 + 发通知」，
 * 需要直接持有 AudioManager / Vibrator / NotificationManager，留 A 区内置，
 * 不新开一组高危能力；发送侧（让对端响铃）仍走能力网关的 `find.ring` 授权。
 */
object FindModule : DualLinkModule, ModuleSettingAware, ModuleSwitchAware {

    /** 稳定 id：改它等于换模块（启用状态、能力授权、设置项都会跟着丢）。 */
    const val MODULE_ID: String = "builtin_find"

    private const val SUB_RING = "ring"
    private const val SUB_STOP = "stop"
    private const val SUB_PING = "ping"

    // ---------------------------------------------------------------- 设置键

    const val SETTING_DURATION = "find_duration"
    const val SETTING_VIBRATE = "find_vibrate"
    const val SETTING_FORCE_VOLUME = "find_force_volume"

    /** 响铃最长时长档位：找不到会自动停，不给「无限响」——那会把电耗光。 */
    val DURATION_OPTIONS: List<String> = listOf("30秒", "60秒", "120秒")

    const val DURATION_DEFAULT = "60秒"

    private const val MIN_DURATION_SECONDS = 5
    private const val MAX_DURATION_SECONDS = 300

    private val DEFAULT_DURATION_SECONDS: Int = DURATION_DEFAULT.removeSuffix("秒").toInt()

    override val id: String = MODULE_ID

    override val name: String = "找手机"

    override val version: String = "1.0.0"

    // ---------------------------------------------------------------- 声明式设置

    override val settings: List<ModuleSetting> = listOf(
        ModuleSetting(
            key = SETTING_DURATION,
            title = "响铃最长时长",
            type = ModuleSettingType.CHOICE,
            defaultValue = DURATION_DEFAULT,
            summary = "超过这个时长还没找到会自动停止，不会一直响到没电；对端再发一次响铃会重新计时",
            options = DURATION_OPTIONS,
        ),
        ModuleSetting(
            key = SETTING_VIBRATE,
            title = "同时震动",
            type = ModuleSettingType.SWITCH,
            defaultValue = "true",
            summary = "响铃期间循环强震动（USAGE_ALARM 波形，不受系统触感/通知震动开关影响），手机塞在包里也能摸到",
        ),
        ModuleSetting(
            key = SETTING_FORCE_VOLUME,
            title = "强制调到最大音量（静音也能听到）",
            type = ModuleSettingType.SWITCH,
            defaultValue = "true",
            summary = "响铃期间把闹钟音量临时提到最大，停止后恢复原档位；走闹钟通道，通知/铃声音量为 0 也不影响",
        ),
    )

    /** 不自定义界面：详情页走宿主声明式渲染；「让对端响铃 / 停止」快捷操作卡由宿主按模块 id 插入。 */
    override val render: ModuleRenderSpec = ModuleRenderSpec(
        title = "找手机",
        supported = false,
    )

    override val about: ModuleAbout = ModuleAbout(
        summary = "一台手机点「找手机」，另一台立即以闹钟通道强响铃 + 循环震动，" +
            "静音状态也能听到；找到后在任一端点「停止响铃」即可。",
        sections = listOf(
            ModuleAboutSection(
                title = "怎么用",
                lines = listOf(
                    "1. 两台设备先连上链路（首页显示已连接）。",
                    "2. 在要发起的那台手机打开「模块 → 找手机」，点「让对端响铃」；首页「连接」卡里也有「找手机」快捷按钮。",
                    "3. 首次使用需要授予能力「查找设备响铃」：详情页按钮会直接授权并响铃，也可在「能力授权」里单独打开。",
                    "4. 另一台手机立即开始响铃 + 震动，并弹出一条「对方正在找这台手机」的通知。",
                    "5. 找到后在响铃那台的通知栏点「停止响铃」，或在发起那台点「停止响铃」；到「响铃最长时长」也会自动停止。",
                ),
            ),
            ModuleAboutSection(
                title = "静音 / 勿扰下的边界",
                lines = listOf(
                    "铃声走 USAGE_ALARM（闹钟通道），不受静音模式影响；闹钟音量关到 0 时也会被临时提到最大，停止后恢复原档位。",
                    "勿扰模式下系统默认允许闹钟，通常仍能响；若你在勿扰设置里把「闹钟」也设为静音，本应用没有通知策略访问权限，无法强制穿透。",
                    "手机静音、锁屏、放包里都不影响响铃与震动；关机、没电、无系统闹钟铃声时无法发声。",
                ),
            ),
            ModuleAboutSection(
                title = "不受哪些开关影响",
                lines = listOf(
                    "不受角色（主力机 / 备用机）影响：两端双向可用。",
                    "不受「通知镜像」总开关、方向开关、消息同步白名单影响——找手机是独立模块。",
                    "只要求：两端链路已连接、两端「找手机」模块都处于启用状态。",
                    "对端发来的响铃帧在模块停用时会被注册表直接丢弃，日志页会写明原因。",
                ),
            ),
            ModuleAboutSection(
                title = "停止与收尾",
                lines = listOf(
                    "通知栏「停止响铃」按钮、发起端「停止响铃」、模块停用、到达最长时长，任一触发都会立刻停声、停震、撤通知。",
                    "停止后会把临时提上去的闹钟音量恢复原档位。",
                    "本机界面在响铃期间也会显示「停止本机响铃」按钮（正在看 DualLink 时可直接点）。",
                ),
            ),
        ),
    )

    // ---------------------------------------------------------------- 帧路由

    override fun frames(): Map<String, ModuleFrameHandler> = mapOf(
        SUB_RING to ModuleFrameHandler(::onRingFrame),
        SUB_STOP to ModuleFrameHandler(::onStopFrame),
        SUB_PING to ModuleFrameHandler(::onPingFrame),
    )

    /** 认领方案里预留的历史内置路径 `/find/ring` `/find/stop`（无 body）。 */
    override val legacyPaths: Map<String, String> = mapOf(
        Paths.FIND_RING to SUB_RING,
        Paths.FIND_STOP to SUB_STOP,
    )

    private fun onRingFrame(host: ModuleHost, frame: Frame) {
        val ctx = host.context
        if (ctx == null) {
            host.log("找手机：宿主上下文缺失，无法响铃")
            return
        }
        val seconds = durationSeconds(ctx)
        val vibrate = vibrateEnabled(ctx)
        val forceVolume = forceVolumeEnabled(ctx)
        val effect = FindAlarm.start(ctx, seconds, vibrate, forceVolume)
        host.log(
            "🔔 ← 对端发起找手机：本机立即响铃 ${seconds} 秒" +
                "（震动=${if (vibrate) "开" else "关"}，强制提音量=${if (forceVolume) "开" else "关"}）：$effect"
        )
    }

    private fun onStopFrame(host: ModuleHost, frame: Frame) {
        val stopped = FindAlarm.stop("对端点了「停止响铃」")
        host.log(if (stopped) "🔕 ← 对端已停止找手机响铃" else "🔕 ← 收到停止响铃指令（本机当前没有在响）")
    }

    private fun onPingFrame(host: ModuleHost, frame: Frame) {
        val ctx = host.context
        host.log(
            "找手机自检：模块启用=${if (ctx == null || ModuleRegistry.isEnabled(ctx, MODULE_ID)) "是" else "否"}，" +
                "响铃时长=${durationSeconds(ctx)} 秒，" +
                "震动=${if (vibrateEnabled(ctx)) "开" else "关"}，" +
                "强制提音量=${if (forceVolumeEnabled(ctx)) "开" else "关"}，" +
                "能力「查找设备响铃」=${if (hasRingGrant(ctx)) "已授权" else "未授权"}，" +
                "链路=${if (host.isConnected) "已连接" else "未连接"}，" +
                "本机正在响=${if (ringing.value) "是" else "否"}"
        )
    }

    // ---------------------------------------------------------------- 发送侧（UI 调用）

    /** 本机是否正在被找手机（被对端触发响铃中）。 */
    val ringing: StateFlow<Boolean> get() = FindAlarm.ringing

    /**
     * 让对端立即响铃。
     *
     * @return 给界面/日志看的一句话结论（成功、被拒原因、链路未连接等）
     */
    fun ringPeer(ctx: Context): String {
        val host = ModuleRegistry.hostOrNull() ?: return "宿主未就绪，稍后再试"
        if (!ModuleRegistry.isEnabled(ctx, MODULE_ID)) return "找手机模块已在「模块」页停用"
        val decision = CapabilityGateway.check(ctx, MODULE_ID, Capability.FIND_DEVICE)
        if (!decision.ok) {
            val reason = (decision as? CapabilityDecision.Denied)?.reason ?: "未授权"
            return "$reason（可在「模块 → 找手机」里点「授权并响铃」）"
        }
        if (!host.isConnected) return "链路未连接，找手机指令没有发出"
        host.send(Paths.FIND_RING, ByteArray(0))
        val secs = durationSeconds(ctx)
        host.log("🔔 → 向对端发出找手机响铃指令（最长 ${secs} 秒）")
        return "已向对端发出响铃指令：最长 ${secs} 秒，找到后可点「停止响铃」"
    }

    /** 让对端停止响铃（幂等；不需要再次校验能力授权，避免撤不回）。 */
    fun stopPeer(ctx: Context): String {
        val host = ModuleRegistry.hostOrNull() ?: return "宿主未就绪，稍后再试"
        if (!ModuleRegistry.isEnabled(ctx, MODULE_ID)) return "找手机模块已在「模块」页停用"
        if (!host.isConnected) return "链路未连接，停止指令没有发出"
        host.send(Paths.FIND_STOP, ByteArray(0))
        host.log("🔕 → 向对端发出停止找手机响铃指令")
        return "已向对端发出停止响铃指令"
    }

    /** 停止本机正在响的找手机（本机界面按钮 / 通知栏按钮都落到这里）。 */
    fun stopLocal(ctx: Context?): Boolean = FindAlarm.stop("本机点了「停止响铃」")

    /** 是否已拿到「查找设备响铃」能力授权（发送侧用）。 */
    fun hasRingGrant(ctx: Context?): Boolean =
        CapabilityGateway.isAllowed(ctx, MODULE_ID, Capability.FIND_DEVICE)

    /** 一键授权「查找设备响铃」。 */
    fun grantRing(ctx: Context?): Boolean =
        CapabilityGateway.grant(ctx, MODULE_ID, Capability.FIND_DEVICE, true)

    // ---------------------------------------------------------------- 启停与设置

    override fun onEnabledChanged(ctx: Context, enabled: Boolean) {
        if (!enabled) {
            if (FindAlarm.stop("模块已停用")) {
                ModuleRegistry.hostOrNull()?.log("找手机：模块停用，已停止本机响铃")
            }
        }
    }

    override fun onSettingChanged(ctx: Context, key: String, value: String) {
        // 时长/震动/音量都是下一次响铃读取；正在响的这一次不打断。
        ModuleRegistry.hostOrNull()?.log("找手机设置变更：$key = $value（下次响铃生效）")
    }

    // ---------------------------------------------------------------- 设置读取（带兜底）

    /**
     * 解析时长档位文本（"30秒" 等）为秒数；非法值退回默认 60 秒，
     * 绝不让 0 秒 / 负数变成「点了找手机却不响」。
     */
    fun parseDurationSeconds(raw: String): Int {
        val n = raw.trim().removeSuffix("秒").toIntOrNull() ?: return DEFAULT_DURATION_SECONDS
        return if (n in MIN_DURATION_SECONDS..MAX_DURATION_SECONDS) n else DEFAULT_DURATION_SECONDS
    }

    fun durationSeconds(ctx: Context?): Int =
        parseDurationSeconds(ModuleSettings.read(ctx, MODULE_ID, setting(SETTING_DURATION)))

    fun vibrateEnabled(ctx: Context?): Boolean =
        ModuleSettings.readBool(ctx, MODULE_ID, setting(SETTING_VIBRATE))

    fun forceVolumeEnabled(ctx: Context?): Boolean =
        ModuleSettings.readBool(ctx, MODULE_ID, setting(SETTING_FORCE_VOLUME))

    private fun setting(key: String): ModuleSetting = settings.first { it.key == key }
}
