package com.duallink.app.ui

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.duallink.app.module.Capability
import com.duallink.app.module.GuardConfirm
import com.duallink.app.module.GuardPolicy
import com.duallink.app.module.CapabilityGateway
import com.duallink.app.module.DualLinkModule
import com.duallink.app.module.ModuleRegistry
import com.duallink.app.module.ModuleRenderSpec
import com.duallink.app.module.ModuleSetting
import com.duallink.app.module.ModuleSettingType
import com.duallink.app.module.ModuleSettings
import com.duallink.app.module.ModuleSource
import com.duallink.app.module.render.ModuleDeclarativeRenderer
import com.duallink.app.module.builtin.AudioModule
import com.duallink.app.module.builtin.ClipModule
import com.duallink.app.module.builtin.FindModule
import com.duallink.app.prefs.Prefs.moduleCapabilities
import com.duallink.app.ui.theme.DualLinkTheme
import com.duallink.proto.Frame
import com.duallink.proto.Paths

/**
 * 模块详情页（模块化方案 §4 P-1）。
 *
 * 一屏回答四件事：这是哪个模块（来源/版本/依赖的宿主 API）、它现在开没开、
 * 它声明了哪些设置（宿主按声明渲染）、它能不能动能力（逐项授权，宿主没实现的一律置灰）。
 *
 * 底部的「自检」按钮是把 `/m/<id>/ping` 走一遍注册表分发：
 * 这是 P-1 里唯一能证明「模块可见且可用」的闭环动作——不走网络、不发真实业务帧。
 */
@Composable
fun ModuleDetailScreen(
    moduleId: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val module = remember(moduleId) { ModuleRegistry.find(moduleId) }
    if (module == null) {
        // 模块可能在进入本页后被注销（P-2 的卸载），不能直接崩
        ModuleMissingContent(moduleId = moduleId, onBack = onBack, modifier = modifier)
        return
    }

    var enabled by remember(module.id) { mutableStateOf(ModuleRegistry.isEnabled(ctx, module.id)) }
    var showAbout by remember(module.id) { mutableStateOf(false) }
    var settingsRefresh by remember(module.id) { mutableStateOf(0) }
    val values = remember(module.id, settingsRefresh) { ModuleSettings.values(ctx, module) }
    val changedCount = remember(module.id, settingsRefresh) {
        ModuleSettings.storedKeys(ctx, module.id).size
    }
    val grants = remember(module.id) {
        val granted = ctx.moduleCapabilities(module.id)
        mutableStateOf(granted)
    }
    var selfCheckResult by remember(module.id) { mutableStateOf("") }
    // 敏感操作对端确认（关闭找手机 / 关闭或修改防丢报警）：等待状态与结果提示
    val pendingRequest by GuardConfirm.pending.collectAsState()
    var guardMsg by remember(module.id) { mutableStateOf("") }
    val guardBusy = pendingRequest?.moduleId == module.id
    val guardNote = when {
        guardBusy && pendingRequest != null -> "等待对端确认：${pendingRequest!!.summary}…"
        guardMsg.isNotEmpty() -> guardMsg
        else -> ""
    }

    // 说明页是详情页的下一层：返回只回退这一层，不打断用户在模块区的浏览位置。
    // 放在所有 remember 之后，避免条件分支改变组合顺序
    val about = module.about
    if (about != null && showAbout) {
        ModuleAboutScreen(
            moduleName = module.name,
            about = about,
            onBack = { showAbout = false },
            modifier = modifier,
        )
        return
    }

    ModuleDetailContent(
        module = module,
        enabled = enabled,
        values = values,
        changedCount = changedCount,
        grantedCapabilities = grants.value,
        selfCheckResult = selfCheckResult,
        guardNote = guardNote,
        guardBusy = guardBusy,
        onBack = onBack,
        onToggleEnabled = { next ->
            if (enabled && !next && GuardPolicy.requiresDisableConfirm(module.id)) {
                // 关闭找手机 / 防丢报警必须经对端确认：发出申请，批准回调里才真正停用
                guardMsg = ""
                GuardConfirm.requestDisable(ctx, module.id) { ok, msg ->
                    if (ok) enabled = false
                    guardMsg = msg
                }
            } else {
                ModuleRegistry.setEnabled(ctx, module.id, next)
                enabled = next
                guardMsg = ""
            }
        },
        onSettingChange = { setting, raw ->
            if (GuardPolicy.requiresSettingConfirm(module.id)) {
                // 修改防丢报警设置同样必须经对端确认；批准回调里才落盘并刷新界面
                guardMsg = ""
                GuardConfirm.requestLostSetting(ctx, setting.key, raw) { ok, msg ->
                    if (ok) settingsRefresh++
                    guardMsg = msg
                }
            } else if (ModuleSettings.write(ctx, module, setting.key, raw)) {
                settingsRefresh++
                ModuleRegistry.notifySettingChanged(ctx, module, setting.key, raw)
            }
        },
        onCapabilityChange = { capability, granted ->
            if (CapabilityGateway.grant(ctx, module.id, capability, granted)) {
                grants.value = ctx.moduleCapabilities(module.id)
            }
        },
        onSelfCheck = {
            val frame = Frame(Paths.moduleFrame(module.id, "ping"), ByteArray(0))
            val handled = ModuleRegistry.dispatch(frame)
            // dispatch 返回 true 只代表「这帧被模块层接管」，不代表模块真的处理了：
            // 停用时它同样返回 true，只是写了「已停用，已丢弃」的日志。这里必须分开说，
            // 否则用户点了自检、看到「已分发」、再去日志页发现被丢弃，会以为是 bug。
            selfCheckResult = when {
                !handled -> "分发未生效：模块层宿主未挂载，或该路径不属于 /m/ 命名空间"
                !enabled -> "模块当前已停用，帧被丢弃：请先打开上方开关再自检（日志页有记录）"
                else -> "已向 ${frame.path} 分发自检帧：处理结果见「日志」页"
            }
        },
        hasAbout = about != null,
        onOpenAbout = { showAbout = true },
        modifier = modifier
    )
}

/** 详情主体（纯参数，便于预览）。 */
@Composable
private fun ModuleDetailContent(
    module: DualLinkModule,
    enabled: Boolean,
    values: Map<String, String>,
    changedCount: Int,
    grantedCapabilities: Set<String>,
    selfCheckResult: String,
    guardNote: String = "",
    guardBusy: Boolean = false,
    onBack: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit,
    onSettingChange: (ModuleSetting, String) -> Unit,
    onCapabilityChange: (Capability, Boolean) -> Unit,
    onSelfCheck: () -> Unit,
    hasAbout: Boolean = false,
    onOpenAbout: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp)
            .padding(top = 38.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回模块列表")
            }
            Column(Modifier.weight(1f)) {
                Text(module.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    "v${module.version} ｜ ${sourceLabel(module.source)} ｜ ${module.id}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("基本信息", style = MaterialTheme.typography.titleSmall)
                Text(
                    "宿主 API：${module.hostApi}（本机支持 ${com.duallink.app.module.ModuleApi.VERSION}）",
                    style = MaterialTheme.typography.labelSmall
                )
                Text(
                    "声明帧路由：" + module.frames().keys.joinToString("、")
                        .ifEmpty { "无" },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "已自定义设置项：$changedCount / ${module.settings.size}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
                if (hasAbout) {
                    // 入口只在模块声明了说明时出现：没有说明的模块不该留一个点进去是空页的按钮
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("使用说明", style = MaterialTheme.typography.bodySmall)
                            Text(
                                "这个模块能做什么、有什么前提和边界",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        FilledTonalButton(onClick = onOpenAbout) { Text("查看") }
                    }
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("启用模块", style = MaterialTheme.typography.bodySmall)
                        Text(
                            "停用后模块收不到任何帧，设置与授权都保留" +
                                if (GuardPolicy.requiresDisableConfirm(module.id)) "；停用需对端确认" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = enabled,
                        enabled = !guardBusy,
                        onCheckedChange = onToggleEnabled,
                    )
                }
            }
        }

        // 对端确认状态 / 结果（发起端）
        if (guardNote.isNotEmpty()) {
            Text(
                guardNote,
                style = MaterialTheme.typography.labelSmall,
                color = if (guardBusy) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
        }

        // 找手机（#18）：设置声明里没有「按钮」类型，响铃动作单独用宿主操作卡承载。
        // 只对内置找手机模块出现，其它模块（含预览用假模块）完全不受影响。
        if (module.id == FindModule.MODULE_ID) {
            FindActionCard(enabled = enabled)
        }

        // 剪贴板同步：磁贴是主入口但系统不会主动摆到面板上，详情页给一键添加（Android 13+）与手动步骤。
        if (module.id == ClipModule.MODULE_ID) {
            ClipGuideCard()
        }

        // 蓝牙耳机流转（2026-12-27）：同「找手机」，动作按钮由宿主操作卡承载。
        if (module.id == AudioModule.MODULE_ID) {
            AudioHandoverCard(enabled = enabled)
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("模块设置", style = MaterialTheme.typography.titleSmall)
                if (GuardPolicy.requiresSettingConfirm(module.id)) {
                    Text(
                        "修改防丢报警设置需要已连接对端并在对端确认后生效；等待期间保持原值。",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                ModuleDeclarativeRenderer(
                    module = module,
                    values = values,
                    enabled = enabled,
                    onSettingChange = onSettingChange
                )
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("能力授权", style = MaterialTheme.typography.titleSmall)
                Text(
                    "授权按「模块 + 能力」逐项记录。宿主没有实现的能力不可授权，也不会在盘上留记录。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                // 能力全集以 CapabilityGateway 的白名单为准，这里只做展示与授权入口
                enumValues<Capability>().forEach { capability ->
                    val hostAllowed = CapabilityGateway.isHostAllowed(capability)
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(capability.title, style = MaterialTheme.typography.bodySmall)
                            Text(
                                if (hostAllowed) {
                                    capability.key
                                } else {
                                    "${capability.key} ｜ 后续版本预留，当前版本不可用"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = hostAllowed && capability.key in grantedCapabilities,
                            // 高级模式（Shizuku）只置灰展示：宿主未实现，不允许打开
                            enabled = hostAllowed && enabled,
                            onCheckedChange = { onCapabilityChange(capability, it) }
                        )
                    }
                }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("自检", style = MaterialTheme.typography.titleSmall)
                Text(
                    "把一帧 /ping 交给注册表分发，验证模块登记、启用状态与帧路由三段都通。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FilledTonalButton(onClick = onSelfCheck) {
                    Text("发送自检帧")
                }
                if (selfCheckResult.isNotEmpty()) {
                    Text(selfCheckResult, style = MaterialTheme.typography.labelSmall)
                }
                if (!enabled) {
                    Text(
                        "模块当前已停用：自检帧会被注册表丢弃，日志页会写明原因",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

/** 模块不存在时的兜底页：给返回入口，不留白屏。 */
@Composable
private fun ModuleMissingContent(
    moduleId: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().padding(horizontal = 14.dp).padding(top = 38.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回模块列表")
            }
            Text("模块不存在", style = MaterialTheme.typography.titleMedium)
        }
        Text(
            "注册表里找不到模块「$moduleId」，它可能已被注销。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error
        )
        Button(onClick = onBack) { Text("返回模块列表") }
    }
}

/** 来源标签，与列表页口径保持一致。 */
private fun sourceLabel(source: ModuleSource): String = when (source) {
    ModuleSource.BUILTIN -> "内置"
    ModuleSource.IMPORTED -> "导入"
}

@Preview(name = "模块详情 · 浅色", showBackground = true)
@Preview(name = "模块详情 · 深色", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ModuleDetailContentPreview() {
    val demo = PreviewDetailModule
    DualLinkTheme(dynamicColor = false) {
        ModuleDetailContent(
            module = demo,
            enabled = true,
            values = ModuleSettingsValuesPreview(),
            changedCount = 1,
            grantedCapabilities = emptySet(),
            selfCheckResult = "已向 /m/preview_module/ping 分发自检帧：结果见「日志」页",
            onBack = {},
            onToggleEnabled = {},
            onSettingChange = { _, _ -> },
            onCapabilityChange = { _, _ -> },
            onSelfCheck = {}
        )
    }
}

/** 预览用假模块：覆盖 SWITCH / TEXT / CHOICE 三种声明控件，不参与正式注册表。 */
private object PreviewDetailModule : DualLinkModule {
    override val id: String = "preview_module"
    override val name: String = "示例模块"
    override val version: String = "1.0.0"
    override val source: ModuleSource = ModuleSource.BUILTIN
    override val settings: List<ModuleSetting> = listOf(
        ModuleSetting(
            key = "switch_demo",
            title = "开关示例",
            type = ModuleSettingType.SWITCH,
            defaultValue = "true",
            summary = "开关类设置项预览",
        ),
        ModuleSetting(
            key = "text_demo",
            title = "文本示例",
            type = ModuleSettingType.TEXT,
            defaultValue = "hello DualLink",
            summary = "文本类设置项预览",
        ),
        ModuleSetting(
            key = "choice_demo",
            title = "选项示例",
            type = ModuleSettingType.CHOICE,
            defaultValue = "标准",
            summary = "单选类设置项预览",
            options = listOf("轻量", "标准", "详细"),
        ),
    )
    override val render: ModuleRenderSpec = ModuleRenderSpec(title = "示例模块", supported = false)
}

/** 预览用的设置初值：直接按声明取默认值，不读 Context。 */
@Composable
private fun ModuleSettingsValuesPreview(): Map<String, String> =
    remember { PreviewDetailModule.settings.associate { it.key to it.defaultValue } }
