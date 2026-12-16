package com.duallink.app.module.builtin

import android.content.Context
import android.service.notification.NotificationListenerService
import com.duallink.app.link.LinkHub
import com.duallink.app.link.LinkState
import com.duallink.app.model.shouldSendNotification
import com.duallink.app.module.DualLinkModule
import com.duallink.app.module.LinkEventAwareModule
import com.duallink.app.module.ListenerEventAwareModule
import com.duallink.app.module.MirrorConfigAwareModule
import com.duallink.app.module.ModuleAbout
import com.duallink.app.module.ModuleAboutSection
import com.duallink.app.module.ModuleHost
import com.duallink.app.module.ModuleRegistry
import com.duallink.app.module.ModuleRenderSpec
import com.duallink.app.module.ModuleSetting
import com.duallink.app.module.ModuleSettingAware
import com.duallink.app.module.ModuleSettingType
import com.duallink.app.module.ModuleSettings
import com.duallink.app.module.ModuleSwitchAware
import com.duallink.app.notif.NotifListenerService
import com.duallink.app.prefs.Prefs.mirrorEnabled
import com.duallink.app.prefs.Prefs.primaryToSecondary
import com.duallink.app.prefs.Prefs.role
import com.duallink.app.prefs.Prefs.secondaryToPrimary

/**
 * 阶段四 #21：靠近自动静音（内置模块）。
 *
 * 【要解决的问题】
 * 两台手机都带在身上时，一条通知本来就会镜像到对端并提醒；如果本机也照常响铃震动，
 * 同一条消息会响两次。本模块让「会镜像到对端的本机通知」在本机保持安静，由对端负责提醒。
 *
 * 【「靠近」怎么判定】
 * 以「两机蓝牙链路已连接」作为靠近：连接态拿不到对端 RSSI（M0 #12 结论），
 * BLE / 经典扫描测距的功耗与后台限制都不划算，用户也确认连接即算靠近。
 *
 * 【怎么让本机不响不震】
 * 不是去改别的应用的通知（系统不允许），而是通过通知监听器向系统申请
 * `HINT_HOST_DISABLE_NOTIFICATION_EFFECTS`：监听器绑定期间系统关闭通知音效
 * （不响铃、不震动），通知照常显示，来电铃声不受影响。
 * 断开 / 关开关 / 停用模块 / 监听器解绑都会撤销申请。
 *
 * 【边界】
 * 系统级抑制作用于本机全部通知，不只镜像白名单里的那些：白名单外应用在本机也会安静。
 * 只在「本机确实在往外发镜像」时生效（总开关开、当前角色的出站方向开），
 * 否则备用机默认不收发时也会被无故静音。
 */
object NearMuteModule : DualLinkModule, LinkEventAwareModule, ModuleSettingAware, ModuleSwitchAware,
    ListenerEventAwareModule, MirrorConfigAwareModule {

    const val MODULE_ID: String = "builtin_near"

    const val SETTING_MUTE = "near_mute"

    /** 撤销全部提示抑制。 */
    private const val HINT_OFF = 0

    override val id: String = MODULE_ID

    override val name: String = "靠近自动静音"

    override val version: String = "1.0.0"

    override val settings: List<ModuleSetting> = listOf(
        ModuleSetting(
            key = SETTING_MUTE,
            title = "靠近时本机静音",
            type = ModuleSettingType.SWITCH,
            defaultValue = "false",
            summary = "两机蓝牙已连接时，本机通知不响铃、不震动，交给对端镜像提醒；断开或关掉开关立刻恢复",
        ),
    )

    override val render: ModuleRenderSpec = ModuleRenderSpec(
        title = "靠近自动静音",
        supported = false,
    )

    override val about: ModuleAbout = ModuleAbout(
        summary = "两台手机靠近（蓝牙已连接）时，本机不再为通知响铃和震动，由另一台手机负责提醒。",
        sections = listOf(
            ModuleAboutSection(
                title = "它怎么判断「靠近」",
                lines = listOf(
                    "以两台手机的蓝牙链路「已连接」作为靠近：连接态拿不到对端 RSSI（M0 实测结论），不做测距；",
                    "只有本机确实在往对端镜像通知时才生效（镜像总开关开着、当前角色的出站方向开着）；",
                    "链路断开、关闭本开关、停用模块或通知监听器断开，都会立即恢复本机提示音。",
                ),
            ),
            ModuleAboutSection(
                title = "它是怎么静音的",
                lines = listOf(
                    "通过系统「通知音效抑制」：本机通知不响铃、不震动，通知本身照常显示在通知栏；",
                    "不是删除通知，也不是修改其他应用的通知设置；",
                    "来电铃声不受影响，对端照常收到镜像通知并正常提醒。",
                ),
            ),
            ModuleAboutSection(
                title = "需要知道的边界",
                lines = listOf(
                    "抑制作用于本机全部通知，不只是会被镜像的那些：开了同步白名单时，白名单外的应用在本机也不会响；",
                    "依赖通知使用权：监听器被系统解绑期间本机提示音会恢复，重新绑定后自动再次静音；",
                    "只影响通知音效，不影响闹钟与来电铃声。",
                ),
            ),
        ),
    )

    /** 当前是否已向系统申请了通知音效抑制（实际生效状态，不是期望值）。 */
    @Volatile
    private var applied: Boolean = false

    // ---------------------------------------------------------------- 事件入口

    override fun onLinkConnected(host: ModuleHost) = sync(host, reason = "链路已连接")

    override fun onLinkDisconnected(host: ModuleHost) = sync(host, reason = "链路已断开")

    override fun onEnabledChanged(ctx: Context, enabled: Boolean) =
        syncFromCtx(ctx, if (enabled) "模块已启用" else "模块已停用")

    override fun onSettingChanged(ctx: Context, key: String, value: String) {
        if (key == SETTING_MUTE) syncFromCtx(ctx, "开关改为 $value")
    }

    /**
     * 监听器（重新）连上：系统解绑时会把我们申请过的 hints 一并清掉，
     * 这里必须无视 applied 的旧值强制重申请一次。
     */
    override fun onListenerConnected(host: ModuleHost) = sync(host, reason = "监听器已连接", force = true)

    override fun onMirrorConfigChanged(host: ModuleHost) = sync(host, reason = "镜像配置变化")

    // ---------------------------------------------------------------- 判定与落地

    /** 开关（声明式设置项）。 */
    fun muteEnabled(ctx: Context?): Boolean =
        ModuleSettings.readBool(ctx, MODULE_ID, settings.first { it.key == SETTING_MUTE })

    /**
     * 此刻是否应当静音本机提示音。
     *
     * 四个条件缺一不可：模块启用、开关打开、链路已连接（靠近）、本机当前在往外镜像通知。
     * 最后一条按 [shouldSendNotification] 同一口径判定，避免「镜像都关了、本机还在静音」。
     */
    fun shouldMute(ctx: Context?): Boolean {
        if (ctx == null) return false
        if (!ModuleRegistry.isEnabled(ctx, MODULE_ID)) return false
        if (!muteEnabled(ctx)) return false
        if (LinkHub.state != LinkState.CONNECTED) return false
        return shouldSendNotification(
            ctx.role, ctx.mirrorEnabled, ctx.primaryToSecondary, ctx.secondaryToPrimary,
        )
    }

    private fun syncFromCtx(ctx: Context, reason: String, force: Boolean = false) {
        val host = ModuleRegistry.hostOrNull() ?: return
        sync(host, reason, force)
    }

    /**
     * 把实际状态对齐到期望状态。幂等：状态没变且不是强制重申请时直接返回，不刷日志。
     */
    private fun sync(host: ModuleHost, reason: String, force: Boolean = false) {
        val ctx = host.context ?: return
        val want = shouldMute(ctx)
        if (want) {
            if (applied && !force) return
            val ok = NotifListenerService.applyListenerHints(
                NotificationListenerService.HINT_HOST_DISABLE_NOTIFICATION_EFFECTS
            )
            if (ok) {
                applied = true
                host.log(
                    if (force) "靠近静音：监听器重连，已重新申请静音（$reason）"
                    else "靠近静音：已生效，连接期间本机通知不响不震，由对端提醒（$reason）"
                )
            } else {
                applied = false
                host.log("靠近静音：需要静音但通知监听器未连接，等监听器连上后自动生效（$reason）")
            }
            return
        }
        if (!applied) return
        applied = false
        val ok = NotifListenerService.applyListenerHints(HINT_OFF)
        if (ok) {
            host.log("靠近静音：已恢复本机提示音（$reason）")
        } else {
            host.log("靠近静音：通知监听器已断开，系统已自动恢复本机提示音（$reason）")
        }
    }
}
