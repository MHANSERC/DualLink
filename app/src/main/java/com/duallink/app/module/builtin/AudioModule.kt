package com.duallink.app.module.builtin

import android.content.Context
import com.duallink.app.audio.AudioBridge
import com.duallink.app.audio.AudioHandover
import com.duallink.app.module.DualLinkModule
import com.duallink.app.module.LinkEventAwareModule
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

/**
 * 蓝牙耳机流转（内置模块，2026-12-27，手动一键流转）。
 *
 * 【做什么】
 * 在连着耳机的手机上点一下，把耳机切到另一台已配对的手机：对端用户确认后，
 * 本机断开该耳机的 A2DP + HFP，对端主动发起 A2DP 连接，结果两端都有明确回执。
 *
 * 【为什么不做成自动触发】
 * 自动触发（播放 / 来电 / 熄屏等）误触代价高——会直接掐断对方正在听的歌或通话；
 * 首版只做「手动一键 + 对端确认」，自动触发留给后续版本单独决策。
 *
 * 【跨模块协作】
 * - 流程状态机与协议编解码在 [AudioHandover] / [AudioHandoverCodec]（宿主静态路由，
 *   不受模块停用影响，避免「一半关了另一半还在发」的死角）；
 * - 蓝牙读状态与反射调用在 [AudioBridge]；
 * - 本模块只负责声明式设置、说明、自检帧，以及把「启停 / 开关变更 / 链路恢复」事件
 *   转成「预热蓝牙代理」与「策略变更中止流转」。
 */
object AudioModule : DualLinkModule, ModuleSwitchAware, ModuleSettingAware, LinkEventAwareModule {

    const val MODULE_ID: String = "builtin_audio"

    /** 总开关设置键：默认关。 */
    const val SETTING_HANDOVER: String = "audio_handover"

    /**
     * 默认允许流转设置键：默认关（2026-12-27 追加）。
     * 打开后，对端请求把耳机切到本机时不再弹确认（弹窗 / 通知），直接回 ack 允许并开始接管。
     * 只会跳过「本机用户点允许」这一步——模块启用、总开关、已配对、正忙、蓝牙/权限检查照旧。
     */
    const val SETTING_AUTO_ACCEPT: String = "audio_auto_accept"

    private const val SUB_PING = "ping"

    override val id: String = MODULE_ID

    override val name: String = "蓝牙耳机流转"

    override val version: String = "1.0.0"

    override val settings: List<ModuleSetting> = listOf(
        ModuleSetting(
            key = SETTING_HANDOVER,
            title = "允许耳机流转",
            type = ModuleSettingType.SWITCH,
            defaultValue = "false",
            summary = "打开后可在本模块把本机已连接的蓝牙耳机一键切到对端；两机都要打开，且耳机已与两台手机系统配对",
        ),
        ModuleSetting(
            key = SETTING_AUTO_ACCEPT,
            title = "默认允许流转",
            type = ModuleSettingType.SWITCH,
            defaultValue = "false",
            summary = "打开后对端请求把耳机切到本机时不再弹确认，直接允许并开始接管；仅在本机信任对端时打开（默认关）",
        ),
    )

    /** 不自定义声明式界面：详情页走宿主渲染 + 宿主按模块 id 插入的操作卡。 */
    override val render: ModuleRenderSpec = ModuleRenderSpec(
        title = "蓝牙耳机流转",
        supported = false,
    )

    override val about: ModuleAbout = ModuleAbout(
        summary = "把当前连在本机的蓝牙耳机一键切到对端手机：对端确认后，本机断开耳机的媒体与通话链路，对端主动连上。",
        sections = listOf(
            ModuleAboutSection(
                title = "前置条件（缺一不可）",
                lines = listOf(
                    "耳机已分别与两台手机在系统蓝牙里完成配对（本模块不负责配对）；",
                    "两台手机都启用本模块且打开「允许耳机流转」开关（默认关闭）；",
                    "两台手机已建立 DualLink 链路；耳机当前连在发起的那台手机上。",
                ),
            ),
            ModuleAboutSection(
                title = "怎么用",
                lines = listOf(
                    "1. 在连着耳机的那台手机打开「模块 → 蓝牙耳机流转」，点设备行的「把「耳机名」切到对端」；在没连耳机的那台手机，点同一设备行的「把「耳机名」拉到本机」可主动拉取；",
                    "2. 对端弹出确认（应用在前台是弹窗，后台 / 锁屏是通知）：点「允许」；对端打开「默认允许流转」时跳过这一步，直接允许；",
                    "3. 持有耳机的那台自动断开耳机的 A2DP 与 HFP，另一台随即连上；连接期间若耳机自己回连原机，原机会再次断开顶回（有窗口与次数上限）；",
                    "4. 结果会显示在卡片上，过程细节可在「日志」页看到（MAC 已脱敏）。",
                ),
            ),
            ModuleAboutSection(
                title = "边界与失败处理",
                lines = listOf(
                    "仅支持经典蓝牙音频（A2DP + HFP），不含 LE Audio；",
                    "对端未配对该耳机、未开开关、正忙或超时未确认，都会明确回执失败原因，本机耳机不受影响；",
                    "「拉到本机」由耳机当前所在的持有方确认并断开；持有方当前没连着该耳机、或持有方没开开关，会被拒绝并给出原因；",
                    "「默认允许流转」默认关闭；打开后对端请求会直接允许（不弹确认 / 通知），仅本机信任对端的设备上建议打开；",
                    "本机已断开后若对端连接失败或超时，本机会自动回滚重新连接耳机（回滚失败会提示去系统蓝牙手动连接）；",
                    "通话中流转会掐断本机正在进行的蓝牙通话，请先结束通话再操作；",
                    "流转期间 DualLink 链路断开会中止流程并回滚本机连接；",
                    "依赖隐藏 API 反射（BluetoothA2dp.connect / disconnect、BluetoothHeadset.disconnect），已在 Android 17 的 HyperOS 4.0 / ColorOS 17 实测可用，其它 ROM 未验证。",
                ),
            ),
        ),
    )

    override fun frames(): Map<String, ModuleFrameHandler> = mapOf(
        SUB_PING to ModuleFrameHandler(::onPingFrame),
    )

    private fun onPingFrame(host: ModuleHost, frame: Frame) {
        val ctx = host.context
        host.log(
            "耳机流转自检：模块启用=${if (ctx == null || ModuleRegistry.isEnabled(ctx, MODULE_ID)) "是" else "否"}，" +
                "开关「允许耳机流转」=${if (handoverEnabled(ctx)) "开" else "关"}，" +
                "「默认允许流转」=${if (autoAcceptEnabled(ctx)) "开" else "关"}，" +
                "蓝牙=${if (ctx != null && AudioBridge.bluetoothOn(ctx)) "开" else "关或未知"}，" +
                "代理=${AudioBridge.proxyStatus()}，" +
                "链路=${if (host.isConnected) "已连接" else "未连接"}"
        )
    }

    /** 开关（声明式设置项）。 */
    fun handoverEnabled(ctx: Context?): Boolean =
        ModuleSettings.readBool(ctx, MODULE_ID, settings.first { it.key == SETTING_HANDOVER })

    /**
     * 「默认允许流转」开关：打开后对端请求跳过本机确认，直接回 ack 允许。
     * 仍受 [canHandover] 与设备校验约束——只是省掉「点允许」这一步。
     */
    fun autoAcceptEnabled(ctx: Context?): Boolean =
        ModuleSettings.readBool(ctx, MODULE_ID, settings.first { it.key == SETTING_AUTO_ACCEPT })

    /** 本机是否允许参与耳机流转：模块启用 + 开关打开。 */
    fun canHandover(ctx: Context?): Boolean =
        ctx != null && ModuleRegistry.isEnabled(ctx, MODULE_ID) && handoverEnabled(ctx)

    /** 模块启停：开启时预热蓝牙代理；停用时中止进行中的流转。 */
    override fun onEnabledChanged(ctx: Context, enabled: Boolean) {
        val app = ctx.applicationContext
        if (enabled) AudioBridge.connectProxies(app)
        AudioHandover.onPolicyChanged(ctx)
    }

    /** 开关变更：打开时预热代理；关闭时中止进行中的流转。 */
    override fun onSettingChanged(ctx: Context, key: String, value: String) {
        if (key != SETTING_HANDOVER) return
        val app = ctx.applicationContext
        if (value.trim().lowercase() == "true") AudioBridge.connectProxies(app)
        AudioHandover.onPolicyChanged(ctx)
    }

    /** 链路刚连上就预热 A2DP / HFP 代理：对端随时可能发来流转请求，不能等收到请求才申请。 */
    override fun onLinkConnected(host: ModuleHost) {
        host.context?.let { AudioBridge.connectProxies(it.applicationContext) }
    }
}
