package com.duallink.app.module

import android.content.Context
import com.duallink.proto.Frame

/**
 * 宿主 API 版本（模块化方案 §4 P-0）。
 *
 * 模块声明自己按哪一代宿主 API 写；宿主只收 [hostApi] 不大于自身版本的模块，
 * 这样老模块装进来最多是「不出现」，而不是运行时按新签名调崩。
 */
object ModuleApi {
    const val VERSION: Int = 1
}

/** 模块来源：内置（随 APK 一起编译）/ 导入（P-2 的 zip 导入，当前只有枚举位）。 */
enum class ModuleSource { BUILTIN, IMPORTED }

/**
 * 模块帧处理入口。
 *
 * 传进来的 `frame.path` 已经是 `/m/<moduleId>/<path>` 全路径，模块自己知道相对路径是什么，
 * 不需要也不允许去解析宿主的内置路径。
 */
fun interface ModuleFrameHandler {
    fun onFrame(host: ModuleHost, frame: Frame)
}

/** 设置项类型（P-0 只做声明，P-1 的模块设置页才按它渲染控件）。 */
enum class ModuleSettingType { SWITCH, TEXT, CHOICE }

/**
 * 声明式设置项：模块自己说清有哪些开关，宿主负责渲染与落盘。
 *
 * [options] 只在 [ModuleSettingType.CHOICE] 下有意义；P-1 的声明式渲染器按它渲染单选项，
 * 为空时退回「只有默认值一项」，避免界面上出现一个点不动的空格子。
 */
data class ModuleSetting(
    val key: String,
    val title: String,
    val type: ModuleSettingType = ModuleSettingType.SWITCH,
    val defaultValue: String = "",
    val summary: String = "",
    val options: List<String> = emptyList(),
)

/** 渲染声明占位（模块化方案 §3「声明式渲染器」，P-1 才消费，P-0 不读不渲染）。 */
data class ModuleRenderSpec(
    val title: String = "",
    val supported: Boolean = false,
)

/** 说明页里的一节：小节标题 + 若干条正文（一条一行，按顺序渲染）。 */
data class ModuleAboutSection(
    val title: String,
    val lines: List<String> = emptyList(),
)

/**
 * 模块使用说明（可选声明，本轮补充）。
 *
 * 为什么放在模块里而不是写进宿主：说明文字天然与功能实现同生共死——功能改了文案要跟着改，
 * 写在宿主里就会出现「宿主还在讲旧流程」的错位。宿主只负责渲染，不认识任何具体模块，
 * 于是模块仍可整体摘除（不声明就没有说明页入口）。
 */
data class ModuleAbout(
    val summary: String = "",
    val sections: List<ModuleAboutSection> = emptyList(),
)

/**
 * 模块宿主视图（模块化方案 §3）。
 *
 * 模块只允许通过它发帧、打日志、查能力，不直接摸 LinkHub 的内部状态——
 * 否则「模块可整体摘除」这个前提就不成立。实现由 LinkHub 提供。
 */
interface ModuleHost {
    val context: Context?
    val capabilities: CapabilityGateway
    fun log(msg: String)
    fun send(path: String, body: ByteArray)

    /**
     * 当前链路是否已连接（只读事实，不暴露会话对象）。
     *
     * 模块发帧前用它判断「这帧到底发不发得出去」：`send()` 在未连接时只会在
     * LinkSession 里记一条丢弃日志，模块侧却会以为已经发出去了。
     * 默认 false 是保守值（没接宿主的测试替身按未连接处理）。
     */
    val isConnected: Boolean get() = false
}

/**
 * 模块接口（模块化方案 §3 / §4 P-0）。
 *
 * 一个模块 = 一组帧路由 + 一份设置声明 + 一份渲染声明占位。宿主不认识任何具体模块，
 * 只按 [id] 查注册表、按 [frames] 分发，于是「加功能」和「改宿主」不再是同一件事。
 *
 * P-0 只把接口立起来：内置功能仍走 LinkHub 的静态路由表，模块帧路由为空，
 * 因此当前行为与改造前完全一致。
 */
interface DualLinkModule {
    /** 稳定标识，只允许字母/数字/下划线/短横线；改它等于换模块，历史授权随之失效。 */
    val id: String

    val name: String

    val version: String

    val source: ModuleSource get() = ModuleSource.BUILTIN

    /** 依赖的宿主 API 版本，见 [ModuleApi.VERSION]。 */
    val hostApi: Int get() = ModuleApi.VERSION

    /** 声明式设置项，宿主渲染、宿主落盘。 */
    val settings: List<ModuleSetting> get() = emptyList()

    /** 渲染声明占位，P-1 的渲染器才读。 */
    val render: ModuleRenderSpec get() = ModuleRenderSpec()

    /**
     * 使用说明（可选）。为 null 时详情页不出现「使用说明」卡片，也就没有说明页入口。
     *
     * 默认 null 而不是空说明：没有说明的模块不该在界面上留一个点进去什么都没有的按钮。
     */
    val about: ModuleAbout? get() = null

    /** 模块内相对路径 -> 处理函数，例如 "post" 对应 `/m/<moduleId>/post`。 */
    fun frames(): Map<String, ModuleFrameHandler> = emptyMap()

    /**
     * 模块接管的历史内置路径 -> 模块内相对路径。
     *
     * 阶段四的 #17–#19 在 [com.duallink.proto.Paths] 里先有常量、没有收发分支，
     * 这些路径既不能凭空消失（旧对端仍可能发），也不该让宿主静态路由表继续为它加分支。
     * 于是由模块在这里声明「`/battery` 归我，落到我的 state 处理」，
     * 注册表据此把无 `/m/` 前缀的旧帧转进模块命名空间；宿主不写死任何模块名。
     */
    val legacyPaths: Map<String, String> get() = emptyMap()
}

/**
 * 链路事件回调（可选实现）。
 *
 * 宿主只往注册表广播「连上了 / 断了」，不认识任何具体模块；
 * 想在上线瞬间主动推一次状态的模块（例如 #17 电量看板）实现它即可，没人实现时广播是空转。
 */
interface LinkEventAwareModule {
    fun onLinkConnected(host: ModuleHost) = Unit

    fun onLinkDisconnected(host: ModuleHost) = Unit

    /**
     * 断开的**带因版本**（#20 防丢报警）。
     *
     * 为什么要多一个参数：单看「断了」这一个事实，模块没法区分
     * 「人自己掐断的」和「手机被拿走 / 走远了」。前者是本机命令触发的（用户点了断开、
     * 或用户主动关了蓝牙），对被拿走的手机来说并不存在风险，报警就是纯骚扰；
     * 后者才是防丢要抓的场景。
     *
     * 默认实现直接转发到 [onLinkDisconnected]：老模块（电量看板等）行为不变，
     * 只有真正关心断开原因的模块（防丢）才重写它。
     *
     * @param expectedByUser true 表示这次断开是本机用户主动发起的（点了「断开」命令）
     */
    fun onLinkDisconnected(host: ModuleHost, expectedByUser: Boolean) = onLinkDisconnected(host)
}

/**
 * 启停变更回调（可选实现）。
 *
 * 有些模块在宿主之外还挂着系统侧入口（#18 剪贴板的 QS 磁贴、常驻通知按钮），
 * 这类入口不会自己感知到「模块被关了」，会留下「开关关了、磁贴还亮着」的矛盾状态。
 * 实现本接口即可在启停落盘后立即同步自己的外部入口；不实现的模块完全不受影响。
 */
interface ModuleSwitchAware {
    fun onEnabledChanged(ctx: Context, enabled: Boolean) = Unit
}

/**
 * 设置变更回调（可选实现）。
 *
 * 设置项默认是「下次生效」：宿主只负责把值落盘，谁读谁按需取。
 * 但有些设置项对应的界面就在模块外面（例如常驻通知按钮的显隐），
 * 用户改完开关立刻看不到变化会以为没生效。这类模块实现本接口即可即时同步。
 */
interface ModuleSettingAware {
    fun onSettingChanged(ctx: Context, key: String, value: String) = Unit
}

/**
 * 通知监听器事件（可选实现，#21 靠近自动静音）。
 *
 * 监听器被系统解绑时，它此前向系统申请的 listener hints 会随绑定一起被清掉；
 * 重绑成功后必须由关心的模块重新申请，否则会停在「以为还静音着、实际早已恢复」的错觉里。
 */
interface ListenerEventAwareModule {
    fun onListenerConnected(host: ModuleHost) = Unit
}

/**
 * 镜像配置变化事件（可选实现，#21 靠近自动静音）。
 *
 * 总开关、角色、同步方向在本机被改动，或采纳了对端同步来的方向时广播。
 * 判定依赖「本机现在是否在往对端镜像」的模块，需要在这个时机重算一次。
 */
interface MirrorConfigAwareModule {
    fun onMirrorConfigChanged(host: ModuleHost) = Unit
}
