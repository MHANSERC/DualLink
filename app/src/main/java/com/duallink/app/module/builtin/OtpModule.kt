package com.duallink.app.module.builtin

import android.content.Context
import com.duallink.app.module.DualLinkModule
import com.duallink.app.module.ModuleAbout
import com.duallink.app.module.ModuleAboutSection
import com.duallink.app.module.ModuleRenderSpec
import com.duallink.app.module.ModuleSetting
import com.duallink.app.module.ModuleSettingType
import com.duallink.app.module.ModuleSettings

/**
 * 验证码复制：从镜像通知里识别验证码，在通知上给出快捷复制按钮，并可选自动写入剪贴板。
 *
 * 为什么单独成一个模块，而不是并进「剪贴板同步」：
 * 剪贴板同步管的是「两台手机之间传剪贴板」（/clip/text 帧、磁贴、发送按钮），
 * 本模块管的是「本机镜像通知 → 本机剪贴板」（不出网、不发帧），两者互不依赖：
 * 关掉剪贴板同步不影响验证码复制，关掉本模块也不影响剪贴板同步。
 *
 * 模块自身的开关（启用/停用）决定识别与按钮是否生效：
 * - 停用后新到达的镜像通知不再识别验证码，也不挂「复制验证码」按钮；
 * - 已挂出的通知不主动重绘（它会在下次同 id 更新或用户划掉时自然消失）。
 *
 * 不新增任何帧路由：只消费镜像通知载荷（[com.duallink.app.notif.NotifPayload]），
 * 协议、权限、清单里的第三方 SDK 条目都不动。
 */
object OtpModule : DualLinkModule {

    /** 稳定 id：一旦改动，历史启用状态与设置项都会「丢失」（盘上按 id 分词）。 */
    const val MODULE_ID: String = "builtin_otp"

    /** 识别到验证码后是否自动写入本机剪贴板（关闭后只保留通知上的快捷复制按钮）。 */
    const val SETTING_AUTO_COPY: String = "auto_copy"

    /** 复制成功后是否撤掉那条镜像通知（手动点按钮或自动复制都算）。 */
    const val SETTING_DISMISS_AFTER_COPY: String = "dismiss_after_copy"

    /** 写入剪贴板时是否打系统「敏感内容」标记（默认关：和普通剪贴板文本一样对输入法可见）。 */
    const val SETTING_SENSITIVE_CLIP: String = "sensitive_clip"

    override val id: String = MODULE_ID

    override val name: String = "验证码复制"

    override val version: String = "1.0.0"

    override val settings: List<ModuleSetting> = listOf(
        ModuleSetting(
            key = SETTING_AUTO_COPY,
            title = "验证码自动写入剪贴板",
            type = ModuleSettingType.SWITCH,
            defaultValue = "true",
            summary = "镜像通知里识别到验证码时自动复制到本机剪贴板，不用点按钮；后台写入被系统拦下时会先拉起透明页补写，" +
                "还被拦下则弹一条「已识别验证码」的点击复制提示（不会悄无声息）。关闭后只在通知上显示按钮，点一下才复制",
        ),
        ModuleSetting(
            key = SETTING_DISMISS_AFTER_COPY,
            title = "复制成功后撤掉镜像通知",
            type = ModuleSettingType.SWITCH,
            defaultValue = "true",
            summary = "复制验证码成功后自动收起那条镜像通知（历史消息里仍保留原文）；关闭后通知继续留在通知栏，需要自己划掉",
        ),
        ModuleSetting(
            key = SETTING_SENSITIVE_CLIP,
            title = "验证码剪贴板标记为敏感内容",
            type = ModuleSettingType.SWITCH,
            // 默认关：与「剪贴板同步」写入的普通文本行为一致，键盘上方的剪贴板候选条会显示验证码，方便直接点选粘贴。
            // 打开后才打系统敏感标记（Android 13+）：候选条/剪贴板浮层预览不显示、输入法不收进剪贴板历史。
            defaultValue = "false",
            summary = "默认关闭：和普通剪贴板文本一样，会出现在键盘上方的剪贴板候选条（选中即可粘贴），也可能被输入法收进剪贴板历史。" +
                "打开后给剪贴板打系统「敏感内容」标记（Android 13+）：键盘候选条与系统剪贴板预览不再显示验证码，输入法也不收进历史",
        ),
    )

    override val render: ModuleRenderSpec = ModuleRenderSpec(
        title = "验证码复制",
        supported = false,
    )

    override val about: ModuleAbout = ModuleAbout(
        summary = "镜像通知里出现验证码时，通知上会多出「复制验证码」按钮，并可自动写进本机剪贴板；" +
            "只处理已经镜像过来的通知，不读短信、不发新协议帧。",
        sections = listOf(
            ModuleAboutSection(
                title = "怎么用",
                lines = listOf(
                    "1. 两台设备已连接并开启通知镜像，另一台手机的通知镜像到本机。",
                    "2. 通知正文里有验证码（带「验证码 / 校验码 / 动态码 / OTP / verification code」等关键词 + 4~8 位数字）时，通知操作区会多出「复制验证码 123456」按钮。",
                    "3. 点按钮即写入本机剪贴板，成功会弹一条 Toast「已复制验证码」，不跳页面；点通知主体仍进入会话历史页，不会触发复制。",
                    "4. 识别到验证码时，通知副标题会直接显示「来自 短信 · 验证码 123456」，折叠状态也看得到；操作按钮在 Android 12+ 要展开通知才显示。",
                    "5. 开启「验证码自动写入剪贴板」后，通知到达就自动复制，不用点按钮；「复制成功后撤掉镜像通知」开关决定复制成功后是否自动收起这条通知。",
                    "6. 后台自动复制没成功时（常见于 ColorOS 未授权「显示在其他应用上层」），会额外弹一条「已识别验证码：123456 / 点此复制到剪贴板」的提示通知，点一下即完成复制。",
                ),
            ),
            ModuleAboutSection(
                title = "怎么识别，以及边界",
                lines = listOf(
                    "只扫描标题 + 最新一条正文，不扫描历史旧消息，避免把旧验证码当成新码。",
                    "必须同时命中关键词与 4~8 位数字才算验证码；群聊里没有关键词的纯数字（接龙、号码）不会触发，宁可漏也不乱复制。",
                    "排除日期时间（2026-12-26、12:30）、金额（¥1000、1000元）、超长数字串（手机号、订单号）、脱敏号码（138****1234）与「尾号1234」这类账号尾号。",
                    "短信 / 银行 / 邮箱 / 各类登录验证码一般能识别；把验证码画在自定义通知布局（RemoteViews）里的应用可能读不到。",
                    "源设备 Android 15+ 会把敏感通知（含多数短信验证码）遮盖，这类通知本来就不会镜像过来，不属于本模块能处理的范围。",
                ),
            ),
            ModuleAboutSection(
                title = "写入方式与系统限制",
                lines = listOf(
                    "写入剪贴板后会回读校验，只有确认写进去才算成功；日志只记验证码位数与结果，不记验证码内容。",
                    "默认和普通剪贴板文本一样写入：会出现在键盘上方的剪贴板候选条，点一下即可粘贴；也可能被输入法收进剪贴板历史。",
                    "不想让验证码露在输入法候选条/剪贴板预览/输入法历史里，可打开「验证码剪贴板标记为敏感内容」（Android 13+）：写入时打系统敏感标记，候选条与系统预览都不显示，输入法也不收进历史。",
                    "部分 ROM（ColorOS 17 实测）会在后台拦截剪贴板写入：此时自动复制会拉起一个看不见的透明页抢焦点补写，写完立刻消失。",
                    "透明页若也被系统的「后台弹出界面」/后台启动限制拦下（ColorOS 未授权「显示在其他应用上层」时两者都会被拦），会降级为「已识别验证码：xxxxxx」的点击复制提示，点一下同样完成复制。",
                    "在系统设置里给 DualLink 打开「显示在其他应用上层」后（小米系还要开「后台弹出界面」），后台自动复制通常就能直接成功，不再弹点击复制提示；提示通知里也有「开启后台自动复制」按钮直达该设置页。",
                ),
            ),
            ModuleAboutSection(
                title = "和其它模块的关系",
                lines = listOf(
                    "本模块独立于「剪贴板同步」：停用剪贴板同步不影响这里，停用本模块也不影响剪贴板同步。",
                    "停用本模块后，新镜像通知不再识别验证码、不再挂复制按钮；设置项全部保留，重新启用即恢复。",
                    "不读短信数据库、不申请额外权限、不需要无障碍，也不改两台手机之间的协议。",
                ),
            ),
        ),
    )

    /** 识别到验证码后是否自动写入剪贴板。只在渲染镜像通知时读一次，开关改动对下一条通知生效。 */
    fun autoCopyEnabled(ctx: Context?): Boolean =
        ModuleSettings.readBool(ctx, MODULE_ID, setting(SETTING_AUTO_COPY))

    /** 复制成功后是否撤掉镜像通知。复制完成那一刻读取，开关改动立即生效。 */
    fun dismissAfterCopyEnabled(ctx: Context?): Boolean =
        ModuleSettings.readBool(ctx, MODULE_ID, setting(SETTING_DISMISS_AFTER_COPY))

    /** 验证码写入剪贴板时是否打系统「敏感内容」标记（默认关：与普通文本一致，键盘候选条可见）。 */
    fun sensitiveClipEnabled(ctx: Context?): Boolean =
        ModuleSettings.readBool(ctx, MODULE_ID, setting(SETTING_SENSITIVE_CLIP))

    /** 按 key 取声明项；key 是本对象里的常量，取不到说明代码写错了，直接抛更容易发现。 */
    private fun setting(key: String): ModuleSetting = settings.first { it.key == key }
}
