package com.duallink.app.ui.theme

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.duallink.app.module.builtin.ArtModule

/**
 * 美术模块的界面配置：模块总开关 + 三项声明式设置的当前值。
 *
 * [enabled] 为 false 时整套 energy 表现全部退场，界面与模块加入前完全一致——
 * 美术模块是「加一层」，不是「换一套」，所以关闭必须是零残留的。
 */
@Immutable
data class ArtConfig(
    val enabled: Boolean = false,
    val glow: Boolean = true,
    val iconHue: Boolean = true,
    val ambient: Boolean = true,
)

/**
 * 美术配置下发通道。组件只读它，不直接读 [ArtState]——
 * 这样 @Preview 可以喂任意组合（开 / 关 / 只开某一项），不必依赖模块注册表。
 */
val LocalArt = staticCompositionLocalOf { ArtConfig() }

/**
 * 美术模块的运行时状态（界面侧唯一事实来源）。
 *
 * 盘上的值仍归模块体系（Prefs 的停用集合 + `module_setting` 前缀下的模块设置），
 * 这里只是把它读出来变成可观察状态：用户在模块页拨开关时，
 * [ArtModule] 通过 `ModuleSwitchAware` / `ModuleSettingAware` 回调把新值推过来，
 * 主题与组件随即重组，不需要等下一次进页面。
 */
object ArtState {

    var config by mutableStateOf(ArtConfig())
        private set

    private var loaded = false

    /** 启动时读一次盘上的值。必须在 `LinkHub.init` 之后调用，否则注册表里还没有模块。 */
    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        sync(ArtModule.readConfig(ctx))
    }

    /** 把模块侧算出的新配置接过来。值没变就不写状态，避免无谓重组。 */
    fun sync(next: ArtConfig) {
        if (next != config) config = next
    }
}
