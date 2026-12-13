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
}
