package com.duallink.app.module.builtin

import android.content.Context
import com.duallink.app.clip.ClipEntrances
import com.duallink.app.clip.ClipGuard
import com.duallink.app.clip.ClipSync
import com.duallink.app.module.DualLinkModule
import com.duallink.app.module.ModuleAbout
import com.duallink.app.module.ModuleAboutSection
import com.duallink.app.module.ModuleFrameHandler
import com.duallink.app.module.ModuleSetting
import com.duallink.app.module.ModuleSettingAware
import com.duallink.app.module.ModuleSettingType
import com.duallink.app.module.ModuleSettings
import com.duallink.app.module.ModuleSwitchAware
import com.duallink.proto.JsonFlat
import com.duallink.proto.Paths

/**
 * 剪贴板同步模块（P2 收口，本轮补 UI 开关与说明页）。
 *
 * 为什么要把 P2 包成模块，而不是继续留在 LinkHub 的静态路由表里：
 * 静态表先于模块层分发，一条路径只要还挂在那里，模块的启停开关就管不到它——
 * 用户把模块关掉、磁贴也灰了，对端发来的帧却照样走静态表落到 [ClipSync]，
 * 开关就成了纯装饰。所以 `/clip/text` 交给 [legacyPaths] 认领，与 #17 电量看板同一条路：
 * 停用即「认领但丢弃」，开关真正生效。
 *
 * 发送侧（磁贴 / 通知按钮 / 透明页）不经过注册表，启用判断由 [ClipSync] 与磁贴自己读
 * [MODULE_ID] 的启用状态，让三个入口共用同一个开关口径。
 */
object ClipModule : DualLinkModule, ModuleSwitchAware, ModuleSettingAware {

    /** 稳定 id：一旦改动，历史启用状态与设置项都会「丢失」（盘上按 id 分词）。 */
    const val MODULE_ID = "clip_sync"

    /** 模块内相对路径，对应宿主路径 [Paths.CLIP_TEXT]。 */
    private const val SUB_TEXT = "text"

    const val KEY_AUTO_APPLY = "auto_apply"
    const val KEY_NOTIF_ACTION = "notif_action"
    const val KEY_TTL_MINUTES = "ttl_minutes"
    const val KEY_FILTER_SENSITIVE = "filter_sensitive"

    /** CHOICE 的取值范围（分钟）；默认值必须落在其中，否则读设置时会退回第一项。 */
    private val TTL_OPTIONS = listOf("1", "5", "15")

    /** 默认有效期（分钟），与 [com.duallink.app.clip.ClipGuard.TTL_MS] 保持一致。 */
    const val DEFAULT_TTL_MINUTES = "5"

    /** 有效期的上限（分钟），直接引用 [ClipGuard.MAX_TTL_MS]，避免两处常量再漂移。 */
    private val MAX_TTL_MINUTES = ClipGuard.MAX_TTL_MS / 60_000L

    override val id: String = MODULE_ID

    override val name: String = "剪贴板同步"

    override val version: String = "1.1.0"

    override val settings: List<ModuleSetting> = listOf(
        ModuleSetting(
            key = KEY_AUTO_APPLY,
            title = "收到对端剪贴板立即写入",
            type = ModuleSettingType.SWITCH,
            // v1.1 起默认关闭：应用层未加密时「静默覆盖剪贴板」是唯一用户无感知的注入面，
            // 改回「通知点一下才写」只多一次点击、功能不丢；已改过设置的老用户不受影响。
            defaultValue = "false",
            summary = "默认关闭：收到只挂确认通知，点一下才写入本机剪贴板。" +
                "开启后收到即写进本机剪贴板、不再弹通知等确认；凭据拦截与过期拒收仍照常生效",
        ),
        ModuleSetting(
            key = KEY_NOTIF_ACTION,
            title = "常驻通知显示「发送剪贴板」按钮",
            type = ModuleSettingType.SWITCH,
            defaultValue = "true",
            summary = "关掉后常驻通知只剩状态文字，磁贴仍可用；下拉面板够不到时这个按钮才是备用入口",
        ),
        ModuleSetting(
            key = KEY_TTL_MINUTES,
            title = "接收内容有效期",
            type = ModuleSettingType.CHOICE,
            defaultValue = DEFAULT_TTL_MINUTES,
            summary = "对端片段超过该时长后不再写入本机剪贴板（只挂「未写入」提示），避免过期内容盖掉你刚复制的东西",
            options = TTL_OPTIONS,
        ),
        ModuleSetting(
            key = KEY_FILTER_SENSITIVE,
            title = "拦截疑似凭据内容",
            type = ModuleSettingType.SWITCH,
            defaultValue = "true",
            summary = "密码、私钥、JWT、银行卡号等会被双向拦截；关闭后这些内容也会同步，请确认风险",
        ),
    )

    /**
     * 说明页正文。
     *
     * 只写当前真实能力（发送手动触发、只支持文本、接收端默认「通知确认」、5 分钟默认有效期），
     * 「任意 App 复制即同步」在无 Shizuku 下仍不成立，不能暗示。v1.1 起因应用层未加密，
     * 「收到即自动写入」改为默认关闭（用户可在设置里自行打开）：凭据拦截与过期拒收不放开，
     * 命中只挂提示通知、不写剪贴板。
     */
    override val about: ModuleAbout = ModuleAbout(
        summary = "把一台手机上复制的一段文字送到另一台手机的剪贴板。发送端点一下触发，" +
            "接收端默认挂出确认通知，点一下才写进本机剪贴板。",
        sections = listOf(
            ModuleAboutSection(
                title = "怎么用",
                lines = listOf(
                    "1. 两台设备先连上链路（首页显示已连接）。",
                    "2. 在发送端复制好文字，下拉快捷设置面板点「同步剪贴板」磁贴；或点常驻通知里的「发送剪贴板」。",
                    "3. 屏幕闪一下就结束：成功与否只弹一条 Toast，不留页面。",
                    "4. 接收端收到后挂出一条「收到对端剪贴板」通知，点一下或按「写入本机剪贴板」才写进去。",
                    "5. 想免去这次点击，可在设置里打开「收到对端剪贴板立即写入」：开启后收到即写进本机剪贴板，不再弹确认通知。",
                ),
            ),
            ModuleAboutSection(
                title = "为什么发送不能全自动",
                lines = listOf(
                    "系统只允许拿到焦点的应用读剪贴板，后台进程读到的永远是空。",
                    "所以没有「复制即发送」：磁贴与通知按钮的作用，就是让一个看不见的透明页抢一次焦点。",
                    "读取时系统可能在屏幕底部提示「已读取剪贴板」，这是系统行为，不是 DualLink 额外上报。",
                    "想做到后台自动捕获需要 Shizuku 或系统特权，本轮不在这个模块范围内。",
                    "写侧看起来该相反，但并不总是：多数系统后台写入能直接成功，部分 ROM（如 ColorOS 17）会用 AppOps 拦下后台写入。",
                    "所以接收端写入成功后一定会回读校验；回读不一致就自动抢前台补写，仍不行才改挂一条「点击写入」通知。",
                ),
            ),
            ModuleAboutSection(
                title = "接收端怎么写进去",
                lines = listOf(
                    "默认「通知确认」：帧到了先校验、过滤，通过后挂出确认通知，点一下才写入本机剪贴板。",
                    "打开「收到对端剪贴板立即写入」后改为「收到即写入」：两项都通过就直接写进本机剪贴板，不弹确认通知。",
                    "写完一定回读校验：只有回读到的内容与对端一致才算成功，不会出现「日志说写了、其实没写进去」。",
                    "后台写入被系统拦下时，会自动拉起一个看不见的透明页抢焦点补写并再次回读校验。",
                    "透明页也补不进去（例如系统禁止后台弹页），才降级成一条「未能自动写入剪贴板」通知，点「写入本机剪贴板」即可写入。",
                    "自动写入是无感知的：对端一发送，你当前的剪贴板就会被覆盖；默认关闭就是为了避免用户无感知的剪贴板覆盖——收到即写入模式请按需自行打开。",
                    "两种模式共用同一套过滤与时效校验，不存在「自动模式放松检查」的分支。",
                ),
            ),
            ModuleAboutSection(
                title = "后台可见与判定准确性",
                lines = listOf(
                    "部分 ROM（ColorOS 17、HyperOS 4 实测）把剪贴板读写做成「进程有没有可见窗口」的系统门：后台时写入可能被静默拦下，回读也拿不到内容。",
                    "给 DualLink 授权系统设置里的「显示在其他应用上层」后，进程在后台也带可见身份，后台写入与回读才有机会通过，日志里的「已写入 / 未确认」才会和真实剪贴板一致。",
                    "这是可选项：不授权也照常工作，只是后台写入很可能被系统拦下，只能判为「未确认」，需要点通知里的「写入本机剪贴板」才真写进去。",
                    "入口：系统设置 → 应用 → DualLink → 显示在其他应用上层；写入没确认时，通知上还会多一个「开启后台可见」按钮，点它直达该设置页。",
                    "小米系 ROM 还有第二道门：HyperOS / MIUI 实测即使已授权「显示在其他应用上层」，后台自动弹页补写仍会被「后台弹出界面」开关拦下，需在同一权限页里把「后台弹出界面」也设为允许；没确认时通知上会多一个「允许后台弹出界面」按钮直达该页。",
                    "授权不放宽任何安全检查：凭据过滤与有效期照旧，判定仍以回读一致或系统变更回调为准，不会因为授了权就把未确认记成成功。",
                ),
            ),
            ModuleAboutSection(
                title = "安全与隐私",
                lines = listOf(
                    "只同步文本：图片、文件、富文本格式一律不支持，按纯文本处理。",
                    "默认拦截疑似凭据（密码、私钥、JWT、Bearer 令牌、钱包地址与助记词、银行卡号、短信验证码、API Key），命中即中止并写日志（只记原因，不记内容）；纯 4~8 位数字的日期、邮编等也会被一并拦下。",
                    "凭据拦截与有效期在自动写入模式下同样生效：命中就不写入，只挂一条「对端剪贴板未写入」提示通知，说明拒收原因。",
                    "对端片段带时间戳，超过有效期（默认 5 分钟，可设置上限 60 分钟）直接丢弃，同样只挂「未写入」提示；明显来自未来的时间戳一样丢弃。",
                    "待确认片段只存内存、不落盘：进程被杀时通知一起消失，不会留下可被误确认的旧内容。",
                    "日志只记字数与结果，不记剪贴板内容。",
                ),
            ),
            ModuleAboutSection(
                title = "关闭这个模块会怎样",
                lines = listOf(
                    "对端发来的剪贴板帧会被注册表直接丢弃，日志页写明「模块已停用」。",
                    "磁贴变灰并提示已关闭；透明页不再读取剪贴板，点下去只会提示模块已关闭。",
                    "已经挂出的「待写入剪贴板」通知会一并撤销：关掉之后不该还存在能写入的入口。",
                    "设置项与授权全部保留，重新打开即恢复，不需要重新配置。",
                ),
            ),
        ),
    )

    /**
     * `/m/clip_sync/text` 与历史路径 `/clip/text` 共用同一个处理函数。
     *
     * 解析逻辑从 LinkHub.routeClipText 原样搬来：帧在进到这里之前，权限与启用状态已由注册表过完。
     */
    override fun frames(): Map<String, ModuleFrameHandler> = mapOf(
        SUB_TEXT to ModuleFrameHandler { host, frame ->
            val ctx = host.context
            if (ctx == null) {
                host.log("剪贴板帧丢弃：上下文尚未就绪")
                return@ModuleFrameHandler
            }
            val m = runCatching { JsonFlat.decode(frame.bodyText()) }.getOrNull()
            if (m == null) {
                host.log("剪贴板帧解析失败（${frame.body.size}B）")
                return@ModuleFrameHandler
            }
            ClipSync.onIncoming(ctx, m)
        }
    )

    /** `/clip/text` 是 P2 阶段先落地的历史内置路径，由本模块接管。 */
    override val legacyPaths: Map<String, String> = mapOf(Paths.CLIP_TEXT to SUB_TEXT)

    /**
     * 启停落盘后同步系统侧入口。
     *
     * 停用时顺手清掉待确认片段：那条通知的 action 指向 [ClipSync.applyPending]，
     * 留着它等于留了一个「模块已关但仍能把对端内容写进剪贴板」的后门。
     */
    override fun onEnabledChanged(ctx: Context, enabled: Boolean) {
        if (!enabled) ClipSync.clearPending(ctx)
        ClipEntrances.refreshAll(ctx)
    }

    /**
     * 设置落盘后同步系统侧入口。
     *
     * 只有「通知按钮」这一项在外面露脸，改完必须立刻重发常驻通知；
     * 时效、过滤与「收到即写入」都是下次校验/下一帧才读，不需要任何刷新动作。
     */
    override fun onSettingChanged(ctx: Context, key: String, value: String) {
        if (key == KEY_NOTIF_ACTION) ClipEntrances.refreshAll(ctx)
    }

    /** 常驻通知是否保留「发送剪贴板」按钮。 */
    fun notifActionEnabled(ctx: Context?): Boolean =
        ModuleSettings.readBool(ctx, MODULE_ID, setting(KEY_NOTIF_ACTION))

    /**
     * 收到对端片段是否直接写入本机剪贴板。
     *
     * 只在 [ClipSync.onIncoming] 里读一次，不做缓存：开关改动后下一帧立即生效，
     * 不需要像通知按钮那样重发常驻通知。
     */
    fun autoApplyEnabled(ctx: Context?): Boolean =
        ModuleSettings.readBool(ctx, MODULE_ID, setting(KEY_AUTO_APPLY))

    /** 是否拦截疑似凭据内容。 */
    fun sensitiveFilterEnabled(ctx: Context?): Boolean =
        ModuleSettings.readBool(ctx, MODULE_ID, setting(KEY_FILTER_SENSITIVE))

    /** 接收片段的有效期（毫秒）。取值非法或超过 [ClipGuard.MAX_TTL_MS] 时退回默认 5 分钟，不让脏数据变成「永久有效」。 */
    fun ttlMs(ctx: Context?): Long {
        val minutes = ModuleSettings.read(ctx, MODULE_ID, setting(KEY_TTL_MINUTES)).toLongOrNull()
        val safe = if (minutes == null || minutes !in 1L..MAX_TTL_MINUTES) DEFAULT_TTL_MINUTES.toLong() else minutes
        return safe * 60_000L
    }

    /** 按 key 取声明项；key 是本对象里的常量，取不到说明代码写错了，直接抛比静默降级更容易发现。 */
    private fun setting(key: String): ModuleSetting = settings.first { it.key == key }
}
