package com.duallink.app.module

import android.content.Context
import com.duallink.app.prefs.Prefs.moduleSettingValue
import com.duallink.app.prefs.Prefs.moduleSettingValues
import com.duallink.app.prefs.Prefs.setModuleSettingValue

/**
 * 模块设置门面（模块化方案 §3「声明式设置」/ §4 P-1）。
 *
 * 落盘在 Prefs 的 `module_setting/<模块 id>/<设置键>` 里，这一层只负责三件事：
 * 按声明取默认值、按类型做归一化、只接受模块**声明过**的键。
 *
 * 为什么不直接把 Context 的读写函数交给界面：设置项的合法取值由模块声明决定，
 * 界面不该知道「这个键该是布尔还是三选一」，也不该有机会往盘里写一个模块读不懂的值。
 */
object ModuleSettings {

    /** 布尔设置里代表「开」的字面量；其余一律归一成 false。 */
    private const val TRUE_LITERAL = "true"

    /**
     * 读一项设置，返回**一定可用**的字符串值。
     *
     * 顺序：盘上的值 → 声明里的默认值 → 该类型的空值兜底。
     * 盘上的值若对当前声明不合法（比如模块升级后把 TEXT 改成 SWITCH），直接忽略它并回到默认值——
     * 让它以「看起来没生效」暴露出来，而不是把脏值喂给模块。
     */
    fun read(ctx: Context?, moduleId: String, setting: ModuleSetting): String {
        val fallback = normalize(setting, setting.defaultValue) ?: emptyFallback(setting)
        if (ctx == null) return fallback
        val stored = ctx.moduleSettingValue(moduleId, setting.key) ?: return fallback
        return normalize(setting, stored) ?: fallback
    }

    /** 布尔设置的便捷读法。 */
    fun readBool(ctx: Context?, moduleId: String, setting: ModuleSetting): Boolean =
        read(ctx, moduleId, setting) == TRUE_LITERAL

    /**
     * 一次性取该模块全部声明项的当前值，交给声明式渲染器直接用。
     * 只返回声明过的键，模块升级删掉的旧键不会被带出来。
     */
    fun values(ctx: Context?, module: DualLinkModule): Map<String, String> =
        module.settings.associate { it.key to read(ctx, module.id, it) }

    /**
     * 写一项设置。返回 false 表示被拒，调用方应当把这句写进日志——
     * 界面点了没反应时，日志里至少能看出是「键没声明」还是「值不合法」。
     */
    fun write(ctx: Context?, module: DualLinkModule, key: String, rawValue: String): Boolean {
        if (ctx == null) return false
        val setting = module.settings.firstOrNull { it.key == key } ?: return false
        val normalized = normalize(setting, rawValue) ?: return false
        ctx.setModuleSettingValue(module.id, setting.key, normalized)
        return true
    }

    /** 把某项设置恢复成声明里的默认值（删掉盘上那条记录，而不是写一条等于默认值的记录）。 */
    fun reset(ctx: Context?, module: DualLinkModule, key: String): Boolean {
        if (ctx == null) return false
        if (module.settings.none { it.key == key }) return false
        ctx.setModuleSettingValue(module.id, key, null)
        return true
    }

    /** 某模块已落盘的设置键（用于「已改过几项」这类只读展示）。 */
    fun storedKeys(ctx: Context?, moduleId: String): Set<String> =
        if (ctx == null) emptySet() else ctx.moduleSettingValues(moduleId).keys

    /** 按设置类型归一化；不合法返回 null。 */
    private fun normalize(setting: ModuleSetting, raw: String): String? = when (setting.type) {
        ModuleSettingType.SWITCH -> when (raw.trim().lowercase()) {
            TRUE_LITERAL -> TRUE_LITERAL
            "false" -> "false"
            // 默认值为空串时视为「开」：开关类声明不写默认值，多半就是想默认打开
            "" -> TRUE_LITERAL
            else -> null
        }
        // 文本项允许空串（用户清空是合法操作），只做去首尾空白
        ModuleSettingType.TEXT -> raw.trim()
        ModuleSettingType.CHOICE -> {
            val options = choiceOptions(setting)
            val trimmed = raw.trim()
            when {
                trimmed in options -> trimmed
                trimmed.isEmpty() && options.isNotEmpty() -> options.first()
                else -> null
            }
        }
    }

    /** 选项为空时退回默认值一项，保证 CHOICE 至少有一个可点的选项。 */
    private fun choiceOptions(setting: ModuleSetting): List<String> =
        if (setting.options.isNotEmpty()) setting.options
        else listOf(setting.defaultValue).filter { it.isNotEmpty() }

    private fun emptyFallback(setting: ModuleSetting): String = when (setting.type) {
        ModuleSettingType.SWITCH -> "false"
        ModuleSettingType.TEXT -> ""
        ModuleSettingType.CHOICE -> choiceOptions(setting).firstOrNull() ?: ""
    }
}
