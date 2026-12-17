package com.duallink.app.module.builtin

import android.content.Context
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
import com.duallink.app.ui.theme.ArtConfig
import com.duallink.app.ui.theme.ArtState
import com.duallink.proto.Frame

/**
 * 美术模块（内置模块）。
 *
 * 【它是什么】
 * 一层可整体开关的视觉皮肤，按 Google「AI 时代视觉识别」的指导做：
 * energy 隐喻、hue-shift 色板、半透明叠层出第三色、灰阶框架做底。
 * 模块只声明「有哪些开关」，界面由宿主按声明渲染；真正的表现全在主题与共享组件里，
 * 宿主与模块互不认识对方。
 *
 * 【为什么不走帧路由】
 * 美术是**本机界面**的事：对端既不需要知道你开了什么皮肤，也不该有办法改它。
 * 所以本模块不发帧、不认领任何历史路径，唯一的路由是自检用的 `/m/builtin_art/ping`。
 *
 * 【开关语义】
 * 「启用模块」是总开关：关掉后 energy 表现全部退场，界面回到模块加入前的样子。
 * 三项设置只管 energy 表现里的三个侧面，默认全开。
 */
object ArtModule : DualLinkModule, ModuleSwitchAware, ModuleSettingAware {

    /** 模块 id，落盘键与授权都挂在它上面，改它等于换模块。 */
    const val MODULE_ID: String = "builtin_art"

    /** 唯一的帧路由：自检。用 `/m/builtin_art/ping` 验「模块装上没、配置读到没」。 */
    private const val SUB_PING = "ping"

    // ---------------------------------------------------------------- 设置键

    const val SETTING_GLOW = "art_glow"
    const val SETTING_ICON_HUE = "art_icon_hue"
    const val SETTING_AMBIENT = "art_ambient"

    private val glowSetting = ModuleSetting(
        key = SETTING_GLOW,
        title = "能量发光",
        type = ModuleSettingType.SWITCH,
        defaultValue = "true",
        summary = "链路状态圆点与主按钮上的发光、渐变、叠层，以及充电、播放时贴着边线随机起伏的能量律动。关掉后只剩标准外观，状态仍然可读",
    )

    private val iconHueSetting = ModuleSetting(
        key = SETTING_ICON_HUE,
        title = "图标主色",
        type = ModuleSettingType.SWITCH,
        defaultValue = "true",
        summary = "卡片标题图标改用单一主色（原来的做法是一律灰阶）。每个入口只认一种颜色，扫起来更快",
    )

    private val ambientSetting = ModuleSetting(
        key = SETTING_AMBIENT,
        title = "环境光",
        type = ModuleSettingType.SWITCH,
        defaultValue = "true",
        summary = "页面最底层铺一层极淡的能量光晕。静态、不随时间动，不影响滚动与切页",
    )

    override val id: String = MODULE_ID

    override val name: String = "美术"

    override val version: String = "1.0.0"

    // ---------------------------------------------------------------- 声明式设置

    /**
     * 全部行为都在这张表里。
     *
     * 声明是唯一事实来源：渲染控件靠它、读取取值靠它、默认值也只在它这里写一次，
     * 避免「界面上关着、代码里按开着跑」这类分裂。
     */
    override val settings: List<ModuleSetting> = listOf(
        glowSetting,
        iconHueSetting,
        ambientSetting,
    )

    /** 不自定义界面：宿主走声明式渲染，详情页按 [settings] 画控件。 */
    override val render: ModuleRenderSpec = ModuleRenderSpec(
        title = "美术",
        supported = false,
    )

    override val about: ModuleAbout = ModuleAbout(
        summary = "一层可整体开关的视觉皮肤：发光、叠层、渐变只在链路状态与主按钮上出现，其余保持安静的灰阶。",
        sections = listOf(
            ModuleAboutSection(
                title = "它按什么做",
                lines = listOf(
                    "energy 隐喻 —— 用半透明层、发光色与响应式渐变告诉人「系统在听 / 在处理 / 准备好了」，平时不发光；",
                    "hue-shift 色板 —— 提亮时向相邻色相偏移（蓝→电光青、红→暖粉），不沿线性曲线插值，浅色不发灰、渐变不发泥；",
                    "叠层出第三色 —— 两层半透明色叠在一起时用加色混合，交汇处出现第三种颜色（1 + 1 = 3）；",
                    "灰阶框架做底 —— 卡片、标签、底栏保持中性灰，energy 只留给真正有用的地方。",
                ),
            ),
            ModuleAboutSection(
                title = "开关与三项设置",
                lines = listOf(
                    "「启用模块」是总开关：关掉后界面回到模块加入前的样子，不留任何残留；",
                    "能量发光 —— 链路状态圆点与两处主按钮（连接、播放/暂停）上的发光与渐变，以及充电、播放时贴着边线随机起伏的能量律动；",
                    "图标主色 —— 卡片标题图标从灰阶改成单一主色；",
                    "环境光 —— 页面最底层一层极淡的光晕，静态不动画。",
                ),
            ),
            ModuleAboutSection(
                title = "不做什么",
                lines = listOf(
                    "不改配色来源：仍然跟随系统动态取色，energy 色是在取到的颜色上偏移出来的；",
                    "不换字体：品牌字体不可随包分发，只对齐字重、字距与行高；",
                    "不碰任何业务逻辑：模块没有业务帧，链路、通知、媒体的行为与它无关。",
                ),
            ),
        ),
    )

    // ---------------------------------------------------------------- 帧路由

    /** 自检：把当前配置原样打出来，方便排查「为什么界面没变 / 变了哪几项」。 */
    override fun frames(): Map<String, ModuleFrameHandler> = mapOf(
        SUB_PING to ModuleFrameHandler(::onPingFrame),
    )

    private fun onPingFrame(host: ModuleHost, frame: Frame) {
        val ctx = host.context
        val config = if (ctx == null) ArtConfig() else readConfig(ctx)
        host.log(
            "美术模块自检：模块=${if (config.enabled) "启用" else "停用"}，" +
                "能量发光=${if (config.glow) "开" else "关"}，" +
                "图标主色=${if (config.iconHue) "开" else "关"}，" +
                "环境光=${if (config.ambient) "开" else "关"}"
        )
    }

    // ---------------------------------------------------------------- 配置读写

    /**
     * 按声明读出当前配置。顺序与宿主一致：盘上的值 → 声明默认值。
     *
     * 读的是模块自己的声明而不是写死键名：模块升级改了设置项，这里自动跟着走。
     */
    fun readConfig(ctx: Context): ArtConfig = ArtConfig(
        enabled = ModuleRegistry.isEnabled(ctx, MODULE_ID),
        glow = ModuleSettings.readBool(ctx, MODULE_ID, glowSetting),
        iconHue = ModuleSettings.readBool(ctx, MODULE_ID, iconHueSetting),
        ambient = ModuleSettings.readBool(ctx, MODULE_ID, ambientSetting),
    )

    // ---------------------------------------------------------------- 变更回调

    /**
     * 启停已落盘：把新配置推给界面。
     *
     * 主题与组件读的是 [ArtState] 里的可观察状态，所以这里一推，全应用立刻换皮肤，
     * 不需要重启、也不需要等下一次进页面。
     */
    override fun onEnabledChanged(ctx: Context, enabled: Boolean) {
        ArtState.sync(readConfig(ctx))
    }

    /** 设置已落盘：同上。 */
    override fun onSettingChanged(ctx: Context, key: String, value: String) {
        ArtState.sync(readConfig(ctx))
    }
}
