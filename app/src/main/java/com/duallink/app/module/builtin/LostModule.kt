package com.duallink.app.module.builtin

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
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
import com.duallink.app.prefs.Prefs.lastPeerId
import com.duallink.app.prefs.Prefs.peerNames
import com.duallink.proto.Frame

/**
 * 阶段四 #20：防丢报警（内置模块）。
 *
 * 【方案结论，来自 M0 实测】
 * Android 的 RFCOMM 连接建立后拿不到对端 RSSI：`BluetoothDevice.readRemoteRssi()`
 * 只在 LE 连接下才有意义，而本项目是经典蓝牙 RFCOMM 单连接，且 BLE 扫描在息屏/后台
 * 被厂商策略限流。所以「用实时 RSSI 判断你离手机多远」这条路在本机不可行，
 * 防丢只能降级成一个**三态判定**：
 *
 * 1. 已连接 —— 什么都不做；
 * 2. 断开后进入冷静期 —— 链路自己在 [LinkSession] 里退避重连，这段窗口内不报警，
 *    否则电梯、地铁、切后台上锁都会误响；
 * 3. 冷静期结束仍未重连 —— 报警（这是「人机分离」在本机唯一可观测的证据）。
 *
 * 【为什么做成模块，而不是塞进设置页】
 * 用户明确要求「开关和设置加到模块里」。于是本模块把全部行为都声明成 [settings]：
 * 总开关、冷静期、报警次数、通知/声音/震动、仅息屏报警。
 * 宿主「模块 → 防丢报警」详情页按声明渲染控件并即时回写（`ModuleSettingAware`），
 * 「启用模块」那个开关由注册表统一管（`ModuleSwitchAware`），本类不画任何 UI。
 *
 * 【不做什么】
 * 不发帧、不定义任何帧路由。防丢是**单机自省**功能：判定依据是本机链路状态与本机传感器，
 * 对端既不需要知道你在报警，也不该有办法让你别报警。
 */
object LostModule : DualLinkModule, LinkEventAwareModule, ModuleSettingAware, ModuleSwitchAware {

    /** 模块 id，落盘键与授权都挂在它上面，改它等于换模块。 */
    const val MODULE_ID: String = "builtin_lost"

    /** 唯一的帧路由：自检。用 `/m/builtin_lost/ping` 验「模块装上没、配置读到没」。 */
    private const val SUB_PING = "ping"

    // ---------------------------------------------------------------- 设置键

    const val SETTING_ALERT = "lost_alert"
    const val SETTING_GRACE = "lost_grace"
    const val SETTING_REPEAT = "lost_repeat"
    const val SETTING_MODE = "lost_mode"
    const val SETTING_RING_SECONDS = "lost_ring_seconds"
    const val SETTING_SHAKE = "lost_shake"
    const val SETTING_SCREEN_OFF_ONLY = "lost_screen_off_only"

    /**
     * 提醒方式的五个档位。
     *
     * 【为什么不用「通知 / 声音 / 震动」三个独立开关】
     * 三个开关能组合出 8 种，但其中大半没人要：只通知不响不震在真丢手机时等于没提醒，
     * 响铃却不震在包里基本听不见。用户要的是「我现在这种场合该怎么被叫住」，
     * 而不是自己去拼开关。所以合成一档 CHOICE，把常见场合直接写进选项名里。
     */
    const val MODE_ALL = "响铃 + 震动 + 通知"
    const val MODE_AV_ONLY = "响铃 + 震动（不弹通知）"
    const val MODE_SOUND_ONLY = "仅响铃"
    const val MODE_VIBRATE_ONLY = "仅震动"
    const val MODE_NOTIFY_ONLY = "仅通知"

    val MODE_OPTIONS: List<String> = listOf(
        MODE_ALL, MODE_AV_ONLY, MODE_SOUND_ONLY, MODE_VIBRATE_ONLY, MODE_NOTIFY_ONLY,
    )

    const val MODE_DEFAULT = MODE_ALL

    /** 单次响铃时长档位。想让声音持续更久就调「报警次数」，而不是把一次拉成无限。 */
    val RING_OPTIONS: List<String> = listOf("3秒", "6秒", "10秒")

    const val RING_DEFAULT = "6秒"

    /** 震感档位。开会/图书馆用「轻」，塞在厚包里用「强」。 */
    val SHAKE_OPTIONS: List<String> = listOf("轻", "标准", "强")

    const val SHAKE_DEFAULT = "标准"

    /** 冷静期档位。0 秒留给「我就想立刻响」的人，默认 20 秒覆盖绝大多数退避重连场景。 */
    val GRACE_OPTIONS: List<String> = listOf("0秒", "10秒", "20秒", "30秒", "60秒")

    const val GRACE_DEFAULT = "20秒"

    /** 报警次数档位。找不到手机时多响几次比响一次有用，但不给「无限响」——那会让人关掉整个功能。 */
    val REPEAT_OPTIONS: List<String> = listOf("1次", "3次", "5次")

    const val REPEAT_DEFAULT = "3次"

    /** 重复报警间隔：15 秒够走两步找一下手机，又不至于连成一片噪音。 */
    private const val REPEAT_INTERVAL_MS = 15_000L

    override val id: String = MODULE_ID

    override val name: String = "防丢报警"

    override val version: String = "1.0.0"

    // ---------------------------------------------------------------- 声明式设置

    /**
     * 全部行为都在这张表里。
     *
     * 声明是唯一事实来源：渲染控件靠它、读取取值靠它、默认值也只在它这里写一次，
     * 避免「界面上关着、代码里按开着跑」这类最伤信任的分裂。
     */
    override val settings: List<ModuleSetting> = listOf(
        ModuleSetting(
            key = SETTING_ALERT,
            title = "断连报警",
            type = ModuleSettingType.SWITCH,
            defaultValue = "true",
            summary = "与对端断开且没有自动重连时报警。关掉后本模块只剩日志，不会再响",
        ),
        ModuleSetting(
            key = SETTING_GRACE,
            title = "冷静期（断开多久才报警）",
            type = ModuleSettingType.CHOICE,
            defaultValue = GRACE_DEFAULT,
            summary = "每次断开链路都会先自己重连；等过这段冷静期仍没连回来才报警，避免过闸机、进电梯时误响",
            options = GRACE_OPTIONS,
        ),
        ModuleSetting(
            key = SETTING_REPEAT,
            title = "报警次数",
            type = ModuleSettingType.CHOICE,
            defaultValue = REPEAT_DEFAULT,
            summary = "冷静期结束后连续报警几次，每次间隔 15 秒。手机塞在包里时多响几次更容易被发现",
            options = REPEAT_OPTIONS,
        ),
        ModuleSetting(
            key = SETTING_MODE,
            title = "提醒方式",
            type = ModuleSettingType.CHOICE,
            defaultValue = MODE_DEFAULT,
            summary = "报警时用什么方式叫你。「响铃 + 震动 + 通知」最稳；开会选「仅震动」；手机塞在包里听不清就选带响铃的",
            options = MODE_OPTIONS,
        ),
        ModuleSetting(
            key = SETTING_RING_SECONDS,
            title = "响铃时长（每次）",
            type = ModuleSettingType.CHOICE,
            defaultValue = RING_DEFAULT,
            summary = "一次报警响多久。嫌吵选 3 秒，房间大就选 10 秒；想持续更久请加「报警次数」，不要指望一次响到地老天荒",
            options = RING_OPTIONS,
        ),
        ModuleSetting(
            key = SETTING_SHAKE,
            title = "震动强度",
            type = ModuleSettingType.CHOICE,
            defaultValue = SHAKE_DEFAULT,
            summary = "轻＝办公室/图书馆；标准＝日常口袋；强＝厚包或外套内袋。走本机震动马达，不受通知渠道震动设置影响",
            options = SHAKE_OPTIONS,
        ),
        ModuleSetting(
            key = SETTING_SCREEN_OFF_ONLY,
            title = "只在息屏时报警",
            type = ModuleSettingType.SWITCH,
            defaultValue = "true",
            summary = "亮屏通常说明手机就在你手上（或你正在用它），这时断开多半是走远了；关掉后只要断开就报",
        ),
    )

    /** 不自定义界面：宿主走声明式渲染，详情页按 [settings] 画控件。 */
    override val render: ModuleRenderSpec = ModuleRenderSpec(
        title = "防丢报警",
        supported = false,
    )

    override val about: ModuleAbout = ModuleAbout(
        summary = "链路意外断开且没有自动重连时，本机响铃 + 震动 + 通知，帮你回头找手机。",
        sections = listOf(
            ModuleAboutSection(
                title = "它怎么判断",
                lines = listOf(
                    "1. 蓝牙连接态拿不到 RSSI（M0 实测结论），所以不能用「距离」判断，只能用「连接还在不在」；",
                    "2. 断开后会先进入冷静期，这段时间链路自己在退避重连，不打扰你；",
                    "3. 冷静期结束仍没连回来，判定为「人机分离」，开始报警。",
                ),
            ),
            ModuleAboutSection(
                title = "什么情况下不报警",
                lines = listOf(
                    "你主动点了「断开」或解除绑定 —— 这是本机命令触发的，不是走远了；",
                    "本机蓝牙被关掉 —— 关蓝牙是人的动作，不是手机被拿走；",
                    "还开着「只在息屏时报警」而屏幕亮着 —— 手机就在你手上；",
                    "模块被停用，或「断连报警」开关关闭。",
                ),
            ),
            ModuleAboutSection(
                title = "报警停止条件",
                lines = listOf(
                    "链路重连成功（对端回来或你走回去）立刻静音并撤掉通知；",
                    "重连不上时按「报警次数」响完就停，不会一直响；",
                    "想在响的过程中停下：重连、关模块开关、或关掉「断连报警」总开关任选其一。",
                ),
            ),
            ModuleAboutSection(
                title = "提醒方式怎么选",
                lines = listOf(
                    "响铃 + 震动 + 通知（默认）—— 在家、在公司都合适，最不容易错过；",
                    "仅震动 —— 开会、图书馆，只让手机自己抖，不发出声音；",
                    "仅响铃 —— 手机在隔壁房间或包里，靠声音找；",
                    "仅通知 —— 不想被打断，事后在通知栏留一条记录；",
                    "响铃时长和震动强度可单独调：「轻」适合桌面，「强」适合外套内袋。",
                ),
            ),
        ),
    )

    // ---------------------------------------------------------------- 运行态

    private val timer = Handler(Looper.getMainLooper())

    /**
     * 装载令牌。每次装载/取消都自增，旧回调醒来发现令牌对不上就直接退出。
     *
     * 为什么不直接靠 `removeCallbacks`：`close()` 与断连广播可能在同一主线程消息里连着发生，
     * 仅靠移除回调容易漏掉已经入队的那一条。令牌是幂等的兜底。
     */
    @Volatile
    private var loadToken: Int = 0

    /** 本轮已响次数。重连成功、用户主动断开、模块停用都会归零。 */
    @Volatile
    private var firedRounds: Int = 0

    /** 报警是否正在响（声音/通知尚未撤）。用来决定重连时要不要调 [LostAlarm.silence]。 */
    @Volatile
    private var alarmActive: Boolean = false

    // ---------------------------------------------------------------- 帧路由

    /** 自检：把当前配置与实际判定条件原样打出来，方便排查「为什么没响 / 为什么响了」。 */
    override fun frames(): Map<String, ModuleFrameHandler> = mapOf(
        SUB_PING to ModuleFrameHandler(::onPingFrame),
    )

    private fun onPingFrame(host: ModuleHost, frame: Frame) {
        val ctx = host.context
        host.log(
            "防丢报警自检：断开报警=${if (alertEnabled(ctx)) "开" else "关"}，" +
                "冷静期=${graceSeconds(ctx)} 秒，报警=${repeatTimes(ctx)} 次，" +
                "提醒方式=${remindMode(ctx)}（通知=${if (notifyEnabled(ctx)) "开" else "关"}／" +
                "声音=${if (soundEnabled(ctx)) "开" else "关"}／" +
                "震动=${if (vibrateEnabled(ctx)) "开" else "关"}），" +
                "响铃=${ringSeconds(ctx)} 秒，震感=${shakeLevel(ctx)}，" +
                "仅息屏=${if (screenOffOnly(ctx)) "是" else "否"}；" +
                "通知权限=${if (LostAlarm.canPost(ctx)) "已授予" else "未授予"}，" +
                "当前装载轮次=$firedRounds"
        )
    }

    // ---------------------------------------------------------------- 链路事件

    /** 连上了：停表、静音、撤通知。这是防丢报警唯一的「正常结束」路径。 */
    override fun onLinkConnected(host: ModuleHost) {
        val wasLoaded = loadToken > 0
        cancelPending()
        if (alarmActive) {
            LostAlarm.silence(host.context)
            alarmActive = false
            host.log("防丢报警：链路已重连，报警停止（本轮已响 $firedRounds 次）")
        } else if (wasLoaded) {
            host.log("防丢报警：冷静期内重连成功，未报警")
        }
        firedRounds = 0
    }

    /**
     * 断开了：按「是否用户主动」决定装载报警。
     *
     * [expectedByUser] 由宿主带上（用户点断开 / 解除绑定 / 关蓝牙命令触发的那一次），
     * 是本模块区分「人自己掐的」与「手机被拿走」的唯一依据。
     */
    override fun onLinkDisconnected(host: ModuleHost, expectedByUser: Boolean) {
        val ctx = host.context
        cancelPending()
        firedRounds = 0
        if (expectedByUser) {
            if (alarmActive) {
                LostAlarm.silence(ctx)
                alarmActive = false
            }
            host.log("防丢报警：这次断开由用户主动发起，不报警")
            return
        }
        if (!alertEnabled(ctx)) {
            host.log("防丢报警：断连报警开关关闭，不装载")
            return
        }
        val grace = graceSeconds(ctx)
        val token = ++loadToken
        timer.postDelayed({ fireOnce(token) }, grace * 1000L)
        host.log("防丢报警：链路断开，${grace} 秒后若仍未重连就报警（共 ${repeatTimes(ctx)} 次）")
    }

    // ---------------------------------------------------------------- 报警判定

    /**
     * 到点判定并报警一次。
     *
     * 判定顺序刻意从「成本最低、最可能是用户意图」的开始：模块还开着吗 → 总开关开着吗 →
     * 蓝牙是不是被关了 → 屏亮着吗。任一条命中就地收手，并写清原因，
     * 免得用户翻日志时只看到「没报警」三个字却不知道为什么。
     */
    private fun fireOnce(token: Int) {
        if (token != loadToken) return
        val host = ModuleRegistry.hostOrNull() ?: return
        val ctx = host.context

        if (ctx == null) {
            host.log("防丢报警：宿主上下文缺失，本轮放弃")
            return
        }
        if (!ModuleRegistry.isEnabled(ctx, MODULE_ID)) {
            host.log("防丢报警：模块已在「模块」页停用，本轮放弃")
            return
        }
        if (!alertEnabled(ctx)) {
            host.log("防丢报警：断连报警开关关闭，本轮放弃")
            return
        }
        // 蓝牙被关掉：这是人的动作（关了蓝牙省电），不是手机被拿走。
        // 读不到适配器状态（无 BLUETOOTH_CONNECT 权限）时按「未知」处理，不因为它拦住报警。
        val adapter = bluetoothAdapter(ctx)
        if (adapter != null && !adapterState(adapter)) {
            host.log("防丢报警：本机蓝牙已关闭，判定为用户主动，本轮不报警")
            return
        }
        if (screenOffOnly(ctx) && isScreenOn(ctx)) {
            host.log("防丢报警：屏幕亮着（本机在手上），本轮不报警")
            return
        }

        val total = repeatTimes(ctx)
        firedRounds += 1
        alarmActive = true
        val effect = LostAlarm.present(
            ctx = ctx,
            peerName = peerName(ctx),
            graceSeconds = graceSeconds(ctx),
            round = firedRounds,
            total = total,
            notifyEnabled = notifyEnabled(ctx),
            soundEnabled = soundEnabled(ctx),
            vibrateEnabled = vibrateEnabled(ctx),
            ringSeconds = ringSeconds(ctx),
            vibrateTimings = vibrateTimings(ctx),
        )
        host.log(
            "防丢报警第 $firedRounds/$total 次：断开已超过 ${graceSeconds(ctx)} 秒仍未重连，" +
                "提醒方式=${remindMode(ctx)}，本机呈现：$effect"
        )

        if (firedRounds < total) {
            val next = ++loadToken
            timer.postDelayed({ fireOnce(next) }, REPEAT_INTERVAL_MS)
        } else {
            host.log("防丢报警：已响满 $total 次，本轮结束；重连或开关一次模块可重新装载")
            alarmActive = false
        }
    }

    // ---------------------------------------------------------------- 启停与设置变更

    override fun onEnabledChanged(ctx: Context, enabled: Boolean) {
        if (enabled) {
            val host = ModuleRegistry.hostOrNull()
            host?.log("防丢报警：模块已启用，下一次意外断开开始生效")
            return
        }
        cancelPending()
        firedRounds = 0
        if (alarmActive) {
            LostAlarm.silence(ctx)
            alarmActive = false
        }
        ModuleRegistry.hostOrNull()?.log("防丢报警：模块已停用，撤销装载并静音")
    }

    /**
     * 设置即时生效。
     *
     * 只处理「需要立刻动手」的两类：关掉总开关 → 取消装载并静音；
     * 关掉声音/震动 → 正在响的这一遍不等它自然结束，直接静音（用户已经明确表示不想被吵）。
     * 冷静期与次数只对下一次断开生效——改配置不该让「正在倒计时」的那一次突然重置。
     */
    override fun onSettingChanged(ctx: Context, key: String, value: String) {
        val host = ModuleRegistry.hostOrNull() ?: return
        host.log("防丢报警设置变更：$key = $value")
        val off = value.trim().equals("false", ignoreCase = true)
        if (key == SETTING_ALERT && off) {
            cancelPending()
            firedRounds = 0
            if (alarmActive) {
                LostAlarm.silence(ctx)
                alarmActive = false
            }
            host.log("防丢报警：总开关已关闭，本轮装载已取消")
            return
        }
        if (key == SETTING_MODE) {
            // 正在响的时候改提醒方式，视为「换一种叫法」，先把上一轮的残留全部撤掉再按新档位继续。
            // 不在这里立刻重放：报警节奏归 fireOnce 管，设置回调只负责别让旧声音留着。
            if (alarmActive) {
                LostAlarm.silence(ctx)
                host.log("防丢报警：提醒方式改为「$value」，当前报警已停止；重连或开关一次模块可重新装载")
                alarmActive = false
                cancelPending()
                firedRounds = 0
            }
            return
        }
        if (key == SETTING_RING_SECONDS || key == SETTING_SHAKE) {
            host.log("防丢报警：提醒细节已改为 $key = $value，下次报警生效")
        }
    }

    // ---------------------------------------------------------------- 辅助

    /** 取消装载。令牌自增 + 清队列双保险，避免「取消后旧回调又跑起来」。 */
    private fun cancelPending() {
        loadToken += 1
        timer.removeCallbacksAndMessages(null)
    }

    /** 按 key 取设置声明。声明是唯一事实来源，取值一律走它，避免各处写死默认值。 */
    private fun settingOf(key: String): ModuleSetting = settings.first { it.key == key }

    fun alertEnabled(ctx: Context?): Boolean =
        ModuleSettings.readBool(ctx, MODULE_ID, settingOf(SETTING_ALERT))

    /**
     * 当前提醒方式。
     *
     * 存进去的值被外部改坏（旧版本残留 `lost_notify` 之类、或被手动改成空串）时退回默认档，
     * 而不是静默变成「什么都不响」——防丢报警静默失败等于这个模块不存在。
     */
    fun remindMode(ctx: Context?): String =
        ModuleSettings.read(ctx, MODULE_ID, settingOf(SETTING_MODE))
            .trim()
            .takeIf { it in MODE_OPTIONS }
            ?: MODE_DEFAULT

    /**
     * 三个呈现项由提醒方式派生，不再各自读一个开关。
     *
     * 这样界面上只有一处选择、代码里也只有一处判定，不会出现「界面上是仅震动、
     * 代码里因为旧开关残留还在响铃」的分裂。
     */
    fun notifyEnabled(ctx: Context?): Boolean = when (remindMode(ctx)) {
        MODE_ALL, MODE_NOTIFY_ONLY -> true
        else -> false
    }

    fun soundEnabled(ctx: Context?): Boolean = when (remindMode(ctx)) {
        MODE_ALL, MODE_AV_ONLY, MODE_SOUND_ONLY -> true
        else -> false
    }

    fun vibrateEnabled(ctx: Context?): Boolean = when (remindMode(ctx)) {
        MODE_ALL, MODE_AV_ONLY, MODE_VIBRATE_ONLY -> true
        else -> false
    }

    /** 单次响铃秒数。同样按档位兜底，坏值退回默认而不是 0（0 秒＝静音报警）。 */
    fun ringSeconds(ctx: Context?): Int =
        ModuleSettings.read(ctx, MODULE_ID, settingOf(SETTING_RING_SECONDS))
            .trim()
            .removeSuffix("秒")
            .toIntOrNull()
            ?.takeIf { it in 1..30 }
            ?: RING_DEFAULT.removeSuffix("秒").toInt()

    /** 震感档位名，日志与自检里用它。 */
    fun shakeLevel(ctx: Context?): String =
        ModuleSettings.read(ctx, MODULE_ID, settingOf(SETTING_SHAKE))
            .trim()
            .takeIf { it in SHAKE_OPTIONS }
            ?: SHAKE_DEFAULT

    /**
     * 与 [shakeLevel] 对应的震动节奏（首元素是延迟，后面是「震、停、震、停」）。
     *
     * 不用单次短震：丢手机时手机多半在包里或口袋里，一次 400ms 的轻震摸不出来；
     * 「强」把每段拉到 1 秒，外套内袋也能感觉到。
     */
    fun vibrateTimings(ctx: Context?): LongArray = when (shakeLevel(ctx)) {
        "轻" -> longArrayOf(0L, 400L, 200L, 400L)
        "强" -> longArrayOf(0L, 1000L, 200L, 1000L, 200L, 1000L)
        else -> longArrayOf(0L, 700L, 250L, 700L, 250L, 700L)
    }

    fun screenOffOnly(ctx: Context?): Boolean =
        ModuleSettings.readBool(ctx, MODULE_ID, settingOf(SETTING_SCREEN_OFF_ONLY))

    /**
     * 冷静期秒数。
     *
     * CHOICE 已由 [ModuleSettings] 按 options 归一化，这里再兜一次底：
     * 万一存进去的值被外部改坏（少个「秒」字、写成空串），退回默认档，
     * 而不是让计时器拿到 0 秒——那等于把冷静期静默地关掉，误报会立刻爆发。
     */
    fun graceSeconds(ctx: Context?): Int =
        ModuleSettings.read(ctx, MODULE_ID, settingOf(SETTING_GRACE))
            .trim()
            .removeSuffix("秒")
            .toIntOrNull()
            ?.takeIf { it in 0..300 }
            ?: GRACE_DEFAULT.removeSuffix("秒").toInt()

    /** 报警次数。同理兜底，最小值钉在 1——0 次等于「报警开关打开但永不响」。 */
    fun repeatTimes(ctx: Context?): Int =
        ModuleSettings.read(ctx, MODULE_ID, settingOf(SETTING_REPEAT))
            .trim()
            .removeSuffix("次")
            .toIntOrNull()
            ?.takeIf { it in 1..10 }
            ?: REPEAT_DEFAULT.removeSuffix("次").toInt()

    /** 对端设备名。取不到就留空，通知文案退回「另一台设备」，不编一个假名字。 */
    private fun peerName(ctx: Context): String = runCatching {
        val pid = ctx.lastPeerId
        if (pid.isBlank()) "" else ctx.peerNames[pid].orEmpty()
    }.getOrDefault("")

    private fun isScreenOn(ctx: Context): Boolean {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
        return pm.isInteractive
    }

    private fun bluetoothAdapter(ctx: Context): BluetoothAdapter? = runCatching {
        (ctx.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter
    }.getOrNull()

    /** 适配器是否开着。读状态本身需要权限，抛异常时按「未知」返回 true，不用它拦报警。 */
    private fun adapterState(adapter: BluetoothAdapter): Boolean = runCatching {
        adapter.isEnabled
    }.getOrDefault(true)
}
