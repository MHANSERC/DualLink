package com.duallink.app.module.builtin

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import com.duallink.app.module.Capability
import com.duallink.app.module.CapabilityDecision
import com.duallink.app.module.CapabilityGateway
import com.duallink.app.module.DualLinkModule
import com.duallink.app.module.LinkEventAwareModule
import com.duallink.app.module.ModuleFrameHandler
import com.duallink.app.module.ModuleHost
import com.duallink.app.module.ModuleRegistry
import com.duallink.app.module.ModuleRenderSpec
import com.duallink.app.module.ModuleSetting
import com.duallink.app.module.ModuleSettingType
import com.duallink.app.module.ModuleSettings
import com.duallink.app.module.ModuleSource
import com.duallink.proto.Frame
import com.duallink.proto.JsonFlat
import com.duallink.proto.Paths
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 电量快照（#17 /battery 电量看板的线上格式）。
 *
 * [level] 取 0..100，读不到时是 -1 —— 用「非法值」而不是 0 表达未知，
 * 免得对端把「读不到」画成「电量 0%」这种惊悚结论。
 */
data class BatterySnapshot(
    val level: Int,
    val charging: Boolean,
    val plugged: Boolean,
    val ts: Long,
) {
    /** 百分比是否可信；false 时界面只画「—」。 */
    val hasLevel: Boolean get() = level in 0..100
}

/** 对端电量 + 本机收到它的时刻（本机时钟，用来算「多久前的数据」）。 */
data class PeerBattery(
    val snapshot: BatterySnapshot,
    val receivedAt: Long,
)

/**
 * 内置电量看板模块（待办 #17 `/battery`：双向电量 + 充电状态 + 看板卡片）。
 *
 * 为什么落成模块而不是往 LinkHub 静态路由表再加一个分支：
 * #17 的现状是「Paths.kt 里 `BATTERY` 常量已定义、全库零引用」，也就是一条隐形状路径。
 * 把它做成 P-1 骨架上的第一个真实内置模块，正好一次验完三件事：
 * 注册表能装真实模块、`/m/` 命名空间能跑真实业务帧、历史内置路径能被模块接管而不改宿主。
 *
 * 帧设计（都挂在 `/m/builtin_battery/` 下，复用既有常量而不新增宿主路径）：
 * - `state`：电量快照。双方都发，谁发谁就是「我的电量」。
 * - `req`：请求对端立刻回报一次（手动刷新用，过 [Capability.BATTERY_READ] 授权）。
 * - `ping`：自检。模块详情页的自检按钮发 `ping`，这里等同 `req` 但不带授权门槛，
 *   保证「模块装没装好」这件事永远可验证。
 * - `alert`：低电量提醒。本机电量跌破阈值时发一次，接收端按**自己的**两项设置
 *   （系统通知 / 震动）决定要不要吵到机主，见 [BatteryAlert]。
 *   一次跌破只发一帧，回升到阈值 +5% 才复位，避免在阈值附近抖动刷屏。
 *
 * 历史路径 `/battery` 通过 [legacyPaths] 映射到 `state`，
 * 于是 Paths.BATTERY 从「零引用的常量」变成有接收方的真实路径，且宿主路由表一行没加。
 */
object BatteryModule : DualLinkModule, LinkEventAwareModule {

    /** 稳定 id：改它等于换模块，历史设置与授权随之失效。 */
    const val MODULE_ID: String = "builtin_battery"

    /** 模块内相对路径。 */
    private const val SUB_STATE = "state"
    private const val SUB_REQ = "req"
    private const val SUB_PING = "ping"

    /**
     * 低电量提醒帧：本机电量跌破阈值时发给对端。
     * 载荷只有「多少电 / 阈值多少 / 是否在充电 / 时间戳」，不带设备信息、不带位置，
     * 让「提醒」这件事不成为新的数据外泄口。
     */
    private const val SUB_ALERT = "alert"

    /** 两个模块设置键，界面与管理页共用同一份声明，不各写一套字面量。 */
    const val SETTING_AUTO_REPORT: String = "auto_report"
    const val SETTING_HOME_CARD: String = "home_card"

    /** 低电量提醒的四项设置键。键名一经发布不能改，改了历史设置会跟着失效。 */
    const val SETTING_LOW_ALERT: String = "low_alert"
    const val SETTING_THRESHOLD: String = "battery_threshold"
    const val SETTING_NOTIFY: String = "alert_notify"
    const val SETTING_VIBRATE: String = "alert_vibrate"

    /**
     * 阈值档位：固定几档而不是任意滑杆。
     * 任意数会让「本机 20% 算低电量、对端以为 15% 才算」这种认知偏差变成日常，
     * 档位化后两端说的「20%」是同一个东西。
     */
    val THRESHOLD_OPTIONS: List<String> = listOf("10%", "20%", "30%", "35%", "40%", "45%", "50%")

    /** 默认档位：20%，也是 Android 系统低电量告警的常用档。 */
    const val THRESHOLD_DEFAULT: String = "20%"

    /**
     * 复位余量。提醒过一次后，电量要回升到「阈值 + 5%」才算解除戒备。
     * 没有这个余量，手机在 20% 上下抖两下就会变成连续提醒——提醒做成噪音就等于没有提醒。
     */
    const val RESET_MARGIN: Int = 5

    override val id: String = MODULE_ID

    override val name: String = "电量看板"

    override val version: String = "1.0.0"

    override val source: ModuleSource = ModuleSource.BUILTIN

    override val settings: List<ModuleSetting> = listOf(
        ModuleSetting(
            key = SETTING_AUTO_REPORT,
            title = "自动上报本机电量",
            type = ModuleSettingType.SWITCH,
            defaultValue = "true",
            summary = "链路连上或电量变化时，把本机百分比与充电状态推给对端；只推这两项，不含设备信息",
        ),
        ModuleSetting(
            key = SETTING_HOME_CARD,
            title = "首页看板卡片",
            type = ModuleSettingType.SWITCH,
            defaultValue = "true",
            summary = "关闭后主页不再显示电量看板卡片，模块本身仍然收帧",
        ),
        ModuleSetting(
            key = SETTING_LOW_ALERT,
            title = "低电量提醒对端",
            type = ModuleSettingType.SWITCH,
            defaultValue = "true",
            summary = "本机电量跌破下面的阈值时，自动给对端发一次提醒；关掉后只在本机记录，不打扰对端",
        ),
        ModuleSetting(
            key = SETTING_THRESHOLD,
            title = "低电量阈值",
            type = ModuleSettingType.CHOICE,
            defaultValue = THRESHOLD_DEFAULT,
            summary = "本机电量低于这一档就提醒对端；回升到阈值 +5% 后才算复位，再次跌破才会提醒第二次",
            options = THRESHOLD_OPTIONS,
        ),
        ModuleSetting(
            key = SETTING_NOTIFY,
            title = "对端低电量时弹系统通知",
            type = ModuleSettingType.SWITCH,
            defaultValue = "true",
            summary = "收到对端的低电量提醒时，在本机通知栏弹一条；这是本机设置，对端无权替你决定",
        ),
        ModuleSetting(
            key = SETTING_VIBRATE,
            title = "对端低电量时震动",
            type = ModuleSettingType.SWITCH,
            defaultValue = "true",
            summary = "收到对端的低电量提醒时震动一下；和上面通知开关相互独立，可只震不弹",
        ),
    )

    /** 不做自定义界面：宿主走声明式渲染，详情页按 [settings] 画控件。 */
    override val render: ModuleRenderSpec = ModuleRenderSpec(
        title = "电量看板",
        supported = false,
    )

    /** 旧对端仍可能发无 `/m/` 前缀的 `/battery`，交给 state 处理，语义完全一致。 */
    override val legacyPaths: Map<String, String> = mapOf(Paths.BATTERY to SUB_STATE)

    // ---------------------------------------------------------------- 对外状态

    private val _peer = MutableStateFlow<PeerBattery?>(null)

    /** 对端电量。界面直接 collect；模块内部收帧时写它。 */
    val peer: StateFlow<PeerBattery?> = _peer.asStateFlow()

    private val _note = MutableStateFlow("")

    /** 最近一次手动操作的结果（授权被拒 / 已请求等），卡片原样展示，避免点了没反应。 */
    val note: StateFlow<String> = _note.asStateFlow()

    /** 上次真正推出去的电量，用来做「变了才推」的抑制，防止每 10s 白刷一对帧。 */
    @Volatile
    private var lastSentLevel: Int = Int.MIN_VALUE

    @Volatile
    private var lastSentCharging: Boolean = false

    private val _lastAlert = MutableStateFlow<LowBatteryAlert?>(null)

    /** 最近一次收到的对端低电量提醒。留作后续界面复用，当前只写不画。 */
    val lastAlert: StateFlow<LowBatteryAlert?> = _lastAlert.asStateFlow()

    /**
     * 提醒闸门。true 表示「还欠对端一次提醒」，false 表示「这次跌破已经提醒过了」。
     *
     * 初始为 true：刚装上模块、链路刚连上时如果本机电量本来就很低，
     * 那也应该让对端知道一次，而不是等到下一次「跌破」——那可能永远等不到。
     * 只在电量回升到阈值 + [RESET_MARGIN] 之后才重新置 true。
     */
    @Volatile
    private var alertArmed: Boolean = true

    // ---------------------------------------------------------------- 帧路由

    override fun frames(): Map<String, ModuleFrameHandler> = mapOf(
        SUB_STATE to ModuleFrameHandler(::onStateFrame),
        SUB_REQ to ModuleFrameHandler(::onRequestFrame),
        // 自检与 req 同体：自检不该被授权状态影响，否则「模块有没有装上」都验不出来
        SUB_PING to ModuleFrameHandler(::onRequestFrame),
        // 低电量提醒是对方主动推来的一次性事件，和 state 一样不做授权判定
        SUB_ALERT to ModuleFrameHandler(::onAlertFrame),
    )

    /** 收到对端电量。不做任何授权判定：数据是对端自愿推来的，本机只是显示。 */
    private fun onStateFrame(host: ModuleHost, frame: Frame) {
        val snapshot = decode(frame.bodyText())
        if (snapshot == null) {
            host.log("电量帧解析失败，已丢弃：${frame.path}（${frame.body.size}B）")
            return
        }
        _peer.value = PeerBattery(snapshot, System.currentTimeMillis())
        host.log("← 对端电量 ${levelText(snapshot)}（${chargeLabel(snapshot)}）")
    }

    /**
     * 收到对端的低电量提醒。
     *
     * 不过能力网关：对方并没有读我本机的任何东西，只是告诉我它快没电了。
     * 要不要响、怎么响，由本机两项设置决定（[SETTING_NOTIFY] / [SETTING_VIBRATE]），
     * 也就是说「发提醒」是对方的事，「被不被吵到」是我的事。
     */
    private fun onAlertFrame(host: ModuleHost, frame: Frame) {
        val alert = BatteryAlert.decode(frame.bodyText(), System.currentTimeMillis())
        if (alert == null) {
            host.log("低电量提醒帧解析失败，已丢弃：${frame.path}（${frame.body.size}B）")
            return
        }
        _lastAlert.value = alert
        val effect = BatteryAlert.present(
            host.context,
            alert,
            notifyEnabled = notifyEnabled(host.context),
            vibrateEnabled = vibrateEnabled(host.context),
        )
        host.log("← 对端电量 ${alert.level}%（低于其阈值 ${alert.threshold}%），本机呈现：$effect")
    }

    /** 对端（或自检）要求本机回报一次电量。 */
    private fun onRequestFrame(host: ModuleHost, frame: Frame) {
        val snapshot = readLocal(host.context)
        if (snapshot == null) {
            host.log("本机电量读取失败，无法回应 ${frame.path}")
            return
        }
        // 顺手做一次低电量判定：对端来问电量，说明它在意，这时候提醒一次最不容易被错过
        watchLowBattery(host, snapshot)
        host.send(Paths.moduleFrame(id, SUB_STATE), encode(snapshot))
        lastSentLevel = snapshot.level
        lastSentCharging = snapshot.charging
        host.log("→ 已回报本机电量 ${levelText(snapshot)}（${frame.path}）")
    }

    // ---------------------------------------------------------------- 链路事件

    override fun onLinkConnected(host: ModuleHost) {
        if (!autoReport(host.context)) {
            host.log("电量看板：自动上报已关闭，连上后不主动推送")
            return
        }
        val snapshot = readLocal(host.context) ?: run {
            host.log("电量看板：连上了但读不到本机电量，跳过首次上报")
            return
        }
        // 链路刚建立就看一眼：如果本机本来就低于阈值，这次连接就是提醒对端的最好时机
        watchLowBattery(host, snapshot)
        host.send(Paths.moduleFrame(id, SUB_STATE), encode(snapshot))
        lastSentLevel = snapshot.level
        lastSentCharging = snapshot.charging
        host.log("→ 链路建立，已上报本机电量 ${levelText(snapshot)}")
    }

    override fun onLinkDisconnected(host: ModuleHost) {
        // 不删对端数据：界面靠 receivedAt 标「多久前」，比直接清空更有用
        host.log("电量看板：链路断开，对端电量停留在 ${_peer.value?.let { ageLabel(it.receivedAt, System.currentTimeMillis()) } ?: "无"}")
    }

    // ---------------------------------------------------------------- 界面入口

    /**
     * 读一次本机电量，并按「变化才推」的规则同步给对端。
     *
     * 界面每 10s 调一次：既刷新卡片上的本机数字，也让对端拿到的值不超过 10s 陈旧。
     * 模块停用或自动上报关闭时只读不推。
     */
    fun refresh(ctx: Context?): BatterySnapshot? {
        val snapshot = readLocal(ctx) ?: return null
        val host = ModuleRegistry.hostOrNull() ?: return snapshot
        if (!ModuleRegistry.isEnabled(host.context, id)) return snapshot
        // 先做低电量判定：自动上报关了不代表低电量提醒也该跟着关，两个开关互不绑架
        watchLowBattery(host, snapshot)
        if (!autoReport(host.context)) return snapshot
        if (snapshot.level == lastSentLevel && snapshot.charging == lastSentCharging) return snapshot
        host.send(Paths.moduleFrame(id, SUB_STATE), encode(snapshot))
        lastSentLevel = snapshot.level
        lastSentCharging = snapshot.charging
        return snapshot
    }

    /**
     * 主动向对端要一次电量（卡片上的「刷新对端」）。
     *
     * 这是本模块唯一过能力网关的动作：它会对**对端**产生行为，必须有「读取对端电量」授权。
     * 被动接收不走网关——对端愿意推，本机拒收没有安全收益，只会让看板一片空白。
     *
     * @return 给界面显示的一句话结论
     */
    fun requestPeer(ctx: Context?): String {
        val host = ModuleRegistry.hostOrNull() ?: return noteAndReturn("宿主未就绪，稍后再试")
        if (!ModuleRegistry.isEnabled(host.context, id)) return noteAndReturn("模块已在「模块」页停用")
        val decision = CapabilityGateway.check(host.context, id, Capability.BATTERY_READ)
        if (!decision.ok) {
            val reason = (decision as? CapabilityDecision.Denied)?.reason ?: "未授权"
            return noteAndReturn("$reason（可在「模块」→「电量看板」里授权）")
        }
        host.send(Paths.moduleFrame(id, SUB_REQ), ByteArray(0))
        return noteAndReturn("已向对端请求电量")
    }

    /** 一键授权：卡片上直接给出通路，省得用户在两页之间找。 */
    fun grantRead(ctx: Context?): Boolean =
        CapabilityGateway.grant(ctx, id, Capability.BATTERY_READ, true)

    /** 是否已拿到「读取对端电量」授权（卡片据此决定按钮文案）。 */
    fun hasReadGrant(ctx: Context?): Boolean =
        CapabilityGateway.isAllowed(ctx, id, Capability.BATTERY_READ)

    private fun noteAndReturn(text: String): String {
        _note.value = text
        return text
    }

    // ---------------------------------------------------------------- 读数与编解码

    /**
     * 读本机电量。
     *
     * 首选 `ACTION_BATTERY_CHANGED` 的粘性广播（带 level/scale/status，能算出百分比与充电状态）；
     * 拿不到时退回 [BatteryManager.BATTERY_PROPERTY_CAPACITY]（只有百分比，充电状态只能留 false）。
     * 两路都读不到返回 null，不编一个假数字。
     */
    fun readLocal(ctx: Context?): BatterySnapshot? {
        if (ctx == null) return null
        var level = -1
        var charging = false
        var plugged = false
        val sticky: Intent? = runCatching {
            ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        if (sticky != null) {
            val raw = sticky.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = sticky.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            if (raw >= 0 && scale > 0) level = (raw * 100) / scale
            val status = sticky.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            plugged = sticky.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        }
        if (level < 0) {
            level = runCatching {
                val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
                bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) ?: -1
            }.getOrDefault(-1)
        }
        if (level < 0) return null
        return BatterySnapshot(
            level = level.coerceIn(0, 100),
            charging = charging,
            plugged = plugged,
            ts = System.currentTimeMillis(),
        )
    }

    private fun encode(s: BatterySnapshot): ByteArray = JsonFlat.encode(
        mapOf(
            "level" to s.level,
            "charging" to s.charging,
            "plugged" to s.plugged,
            "ts" to s.ts,
        )
    ).toByteArray(Charsets.UTF_8)

    /** 解析电量帧；字段缺失按「未知 / 未充电」兜底，整体不是合法 JSON 才返回 null。 */
    private fun decode(text: String): BatterySnapshot? {
        val map = runCatching { JsonFlat.decode(text) }.getOrNull() ?: return null
        val level = (map["level"] as? Number)?.toInt() ?: -1
        val charging = map["charging"] as? Boolean ?: false
        val plugged = map["plugged"] as? Boolean ?: false
        val ts = (map["ts"] as? Number)?.toLong() ?: System.currentTimeMillis()
        return BatterySnapshot(
            level = level.coerceIn(-1, 100),
            charging = charging,
            plugged = plugged,
            ts = ts,
        )
    }

    private fun autoReport(ctx: Context?): Boolean {
        val setting = settings.first { it.key == SETTING_AUTO_REPORT }
        return ModuleSettings.readBool(ctx, id, setting)
    }

    // ---------------------------------------------------------------- 低电量提醒

    /**
     * 低电量判定与发帧。三处调用：界面刷新、链路建立、对端来问电量。
     *
     * 防刷屏靠两道闸：
     * 1. [alertArmed] —— 一次跌破只提醒一次，提醒后闸门关闭；
     * 2. 复位线 = 阈值 + [RESET_MARGIN] —— 电量必须先明显回升才重新上膛，
     *    于是在 20% 上下抖动不会连发，只有「真的掉下去又被充回来又再掉下去」才响第二次。
     */
    private fun watchLowBattery(host: ModuleHost, snapshot: BatterySnapshot) {
        if (!snapshot.hasLevel) return
        val threshold = thresholdValue(host.context)

        if (snapshot.level >= threshold + RESET_MARGIN) {
            if (!alertArmed) {
                host.log("本机电量回升到 ${snapshot.level}%，低电量提醒已复位（阈值 $threshold%）")
            }
            alertArmed = true
            return
        }
        // 还在阈值以上：什么都不做，只是保持闸门原状
        if (snapshot.level >= threshold) return
        if (!alertArmed) return

        // 先关闸门再判开关：总开关关着时跨过阈值也算「已经提醒过这一刻」，
        // 免得用户事后打开开关时，收到一条早就过时的旧提醒
        alertArmed = false
        if (!lowAlertEnabled(host.context)) {
            host.log("本机电量 ${snapshot.level}% 已低于阈值 $threshold%，但提醒总开关关闭，未打扰对端")
            return
        }
        val alert = LowBatteryAlert(
            level = snapshot.level,
            threshold = threshold,
            charging = snapshot.charging,
            ts = System.currentTimeMillis(),
        )
        host.send(Paths.moduleFrame(id, SUB_ALERT), BatteryAlert.encode(alert))
        host.log("→ 本机电量 ${snapshot.level}% 低于阈值 $threshold%，已提醒对端")
    }

    /** 按 key 取设置声明。声明是唯一事实来源，取值一律走它，避免各处写死默认值。 */
    private fun settingOf(key: String): ModuleSetting = settings.first { it.key == key }

    private fun lowAlertEnabled(ctx: Context?): Boolean =
        ModuleSettings.readBool(ctx, id, settingOf(SETTING_LOW_ALERT))

    private fun notifyEnabled(ctx: Context?): Boolean =
        ModuleSettings.readBool(ctx, id, settingOf(SETTING_NOTIFY))

    private fun vibrateEnabled(ctx: Context?): Boolean =
        ModuleSettings.readBool(ctx, id, settingOf(SETTING_VIBRATE))

    /**
     * 当前阈值。CHOICE 已由 [ModuleSettings] 按 options 归一化过，
     * 这里再兜一次底：万一存进去的值被外部改坏（少个百分号、写成空串），
     * 退回默认档而不是让比较逻辑崩掉或把阈值当成 0。
     */
    fun thresholdValue(ctx: Context?): Int =
        ModuleSettings.read(ctx, id, settingOf(SETTING_THRESHOLD))
            .trim()
            .removeSuffix("%")
            .toIntOrNull()
            ?.takeIf { it in 1..100 }
            ?: THRESHOLD_DEFAULT.removeSuffix("%").toInt()

    /** 电量文案：读不到统一画「—」，不画 0%。 */
    fun levelText(s: BatterySnapshot?): String = when {
        s == null || !s.hasLevel -> "—"
        else -> "${s.level}%"
    }

    /** 充电状态文案（双向共用，避免两端各写一套措辞）。 */
    fun chargeLabel(s: BatterySnapshot?): String = when {
        s == null -> "未知"
        s.charging && s.hasLevel && s.level >= 100 -> "已充满"
        s.charging -> "充电中"
        s.plugged -> "已插电未充电"
        else -> "未充电"
    }

    /** 「多久前的数据」。超过 1 分钟按分算，够用且不需要格式化日期。 */
    fun ageLabel(receivedAt: Long, now: Long): String {
        val sec = ((now - receivedAt) / 1000).coerceAtLeast(0)
        return when {
            sec < 5 -> "刚刚"
            sec < 60 -> "${sec} 秒前"
            sec < 3600 -> "${sec / 60} 分钟前"
            else -> "${sec / 3600} 小时前"
        }
    }
}
