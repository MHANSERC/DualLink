package com.duallink.app.module

import android.content.Context
import com.duallink.app.link.LinkHub
import com.duallink.app.prefs.Prefs.grantModuleCapability
import com.duallink.app.prefs.Prefs.isModuleEnabled
import com.duallink.app.prefs.Prefs.moduleCapabilities

/**
 * 能力清单（模块化方案 §3「能力网关」）。
 *
 * 模块能干什么，以这里的枚举为全集；枚举本身不代表已授权——授权按「模块 + 能力」
 * 一对一记在 Prefs 里，模块没拿到就不许动手。
 */
enum class Capability(val key: String, val title: String) {
    NOTIF_MIRROR("notif.mirror", "通知镜像"),
    MEDIA_CONTROL("media.control", "音乐播放控制"),
    FIND_DEVICE("find.ring", "查找设备响铃"),
    POKE("poke.vibrate", "轻碰震动"),
    BATTERY_READ("battery.read", "读取对端电量"),
    SHIZUKU_SHELL("shizuku.shell", "Shizuku 高级命令（后续版本）"),
}

/**
 * 校验结论。
 *
 * 用密封类而不是 Boolean：调用方要能把「为什么被拒」原样打进日志，
 * 否则线上只会看到「模块功能没反应」，排查全靠猜。
 */
sealed class CapabilityDecision {
    object Allowed : CapabilityDecision()
    data class Denied(val reason: String) : CapabilityDecision()

    val ok: Boolean get() = this is Allowed
}

/**
 * 能力网关（模块化方案 §3「能力网关」/ §4 P-0）。
 *
 * 所有副作用入口都先过这里：白名单 → 模块是否启用 → 该模块是否拿到这项能力。
 * 三道全过才放行，任何一个不过都返回 [CapabilityDecision.Denied] 并带原因。
 *
 * P-0 只把骨架和判定顺序定下来，还没有模块真正调它（内置功能仍在 LinkHub 内部直连），
 * 所以加这层不改变任何现有行为。
 */
object CapabilityGateway {

    /**
     * 宿主当前**真正实现**的能力。
     *
     * [Capability.SHIZUKU_SHELL] 故意不在里面：方案 §10.4 定的是 v2 只留口不实现，
     * 留口的位置在 [shizuku]，不在白名单。
     */
    private val HOST_WHITELIST: Set<Capability> = setOf(
        Capability.NOTIF_MIRROR,
        Capability.MEDIA_CONTROL,
        Capability.FIND_DEVICE,
        Capability.POKE,
        Capability.BATTERY_READ,
    )

    fun isHostAllowed(capability: Capability): Boolean = capability in HOST_WHITELIST

    /** 模块声明的能力里，宿主真正认的那部分（启动自检 / 设置页展示用）。 */
    fun supported(declared: Collection<Capability>): List<Capability> = declared.filter { isHostAllowed(it) }

    /**
     * 完整校验。顺序固定：白名单 → 上下文 → 模块启用 → 单项授权。
     * 白名单放最前，是为了「模块声明了宿主没有的能力」这种配置错误能第一时间暴露。
     */
    fun check(ctx: Context?, moduleId: String, capability: Capability): CapabilityDecision {
        if (!isHostAllowed(capability)) {
            return CapabilityDecision.Denied("能力未在宿主白名单内：${capability.key}")
        }
        if (ctx == null) return CapabilityDecision.Denied("宿主上下文未就绪")
        if (!ctx.isModuleEnabled(moduleId)) return CapabilityDecision.Denied("模块已停用：$moduleId")
        if (capability.key !in ctx.moduleCapabilities(moduleId)) {
            return CapabilityDecision.Denied("未授权：$moduleId / ${capability.key}")
        }
        return CapabilityDecision.Allowed
    }

    /** 只要结论的简化入口。 */
    fun isAllowed(ctx: Context?, moduleId: String, capability: Capability): Boolean =
        check(ctx, moduleId, capability).ok

    /**
     * 授权变更入口。
     *
     * P-0 没有任何 UI 调它（方案要求不做 UI 变化），留给 P-1 的模块设置页。
     * 宿主没实现的能力一律拒绝授权，避免盘上留下一条永远不可能生效的授权。
     */
    fun grant(ctx: Context?, moduleId: String, capability: Capability, granted: Boolean): Boolean {
        if (!isHostAllowed(capability)) return false
        if (ctx == null) return false
        ctx.grantModuleCapability(moduleId, capability.key, granted)
        return true
    }

    /**
     * 统一脱敏出口。
     *
     * 模块要留痕的文本必须过这里，不许自己拼掩码规则——否则 logcat / 环形缓冲 / UI 面板
     * 会各自出现一套马赛克口径，排查时对不上。
     */
    fun redact(text: String): String = LinkHub.redactForLog(text)

    /** Shizuku 预留位（方案 §10.4：v2 只留口，不实现）。 */
    val shizuku: ShizukuBridge get() = ShizukuBridge
}

/**
 * Shizuku 高级模式预留（模块化方案 §10.4）。
 *
 * 两个空实现恒返回「不支持」，调用方只看返回值、不需要知道自己跑在哪个版本上；
 * 真正接入前要先做可行性验证，并按第八章硬规则先改 libs.versions.toml 拿批准，
 * 那不属于 P-0 范围。
 */
object ShizukuBridge {

    const val REASON: String = "不支持：Shizuku 高级模式为后续版本预留，当前版本未实现"

    fun available(): Boolean = false

    @Suppress("UNUSED_PARAMETER")
    fun exec(cmd: String): String = REASON
}
