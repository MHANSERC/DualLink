package com.duallink.app.module.render

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.duallink.app.module.DualLinkModule
import com.duallink.app.module.ModuleRenderSpec
import com.duallink.app.module.ModuleSetting
import com.duallink.app.module.ModuleSettingType
import com.duallink.app.module.ModuleSource
import com.duallink.app.ui.theme.DualLinkTheme

/**
 * 声明式渲染器（模块化方案 §3「声明式渲染器」/ §4 P-1）。
 *
 * 宿主不认识任何具体模块的界面：它只读 [DualLinkModule.settings] 这份声明，
 * 按 [ModuleSettingType] 挑控件把设置项画出来。于是「模块加一个开关」只需要改声明，
 * 不用改宿主，也不用为每个模块单独写一屏设置页。
 *
 * 三条约定：
 * - 值一律由调用方以「已归一化的字符串」传入，渲染器不碰存储、不做类型判断；
 * - 模块被停用时控件整体置灰但不隐藏（隐藏会让人以为设置丢了）；
 * - 声明没有设置项时显式说明，而不是留一片空白。
 */
@Composable
fun ModuleDeclarativeRenderer(
    module: DualLinkModule,
    values: Map<String, String>,
    enabled: Boolean,
    onSettingChange: (ModuleSetting, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spec: ModuleRenderSpec = module.render
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            // 标题缺省时退回模块名：声明没写标题是最常见的手滑
            spec.title.ifEmpty { module.name },
            style = MaterialTheme.typography.titleSmall
        )
        if (!spec.supported) {
            Text(
                "该模块未声明自定义界面：以下设置项由宿主按声明渲染",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (!enabled) {
            Text(
                "模块已停用：这里的值仍会保存，但模块收不到任何帧",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error
            )
        }
        if (module.settings.isEmpty()) {
            Text(
                "该模块没有声明任何设置项",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        module.settings.forEach { setting ->
            SettingRow(
                setting = setting,
                value = values[setting.key] ?: setting.defaultValue,
                enabled = enabled,
                onValueChange = { onSettingChange(setting, it) }
            )
        }
    }
}

/** 单个设置项：按类型分派到三种控件。 */
@Composable
private fun SettingRow(
    setting: ModuleSetting,
    value: String,
    enabled: Boolean,
    onValueChange: (String) -> Unit,
) {
    when (setting.type) {
        ModuleSettingType.SWITCH -> Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(setting.title, style = MaterialTheme.typography.bodySmall)
                if (setting.summary.isNotEmpty()) {
                    Text(
                        setting.summary,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Switch(
                checked = value.toBooleanStrictOrNull() ?: false,
                enabled = enabled,
                onCheckedChange = { onValueChange(it.toString()) }
            )
        }

        ModuleSettingType.TEXT -> OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(setting.title) },
            // supportingText 是 Composable lambda，空摘要时让 lambda 什么都不画
            supportingText = { if (setting.summary.isNotEmpty()) Text(setting.summary) },
            singleLine = true,
        )

        ModuleSettingType.CHOICE -> Column(Modifier.fillMaxWidth()) {
            Text(setting.title, style = MaterialTheme.typography.bodySmall)
            if (setting.summary.isNotEmpty()) {
                Text(
                    setting.summary,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            // 选项为空时只显示默认值一项，避免出现「一个都点不了」的空列表
            val options = setting.options.ifEmpty {
                listOf(setting.defaultValue).filter { it.isNotEmpty() }
            }
            options.forEach { option ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .selectable(
                            selected = option == value,
                            enabled = enabled,
                            role = Role.RadioButton,
                            onClick = { onValueChange(option) }
                        )
                        .padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = option == value,
                        onClick = { onValueChange(option) },
                        enabled = enabled
                    )
                    Text(option, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

/** 预览专用模块：三种设置类型各一项，且不声明自定义界面。 */
private object PreviewRendererModule : DualLinkModule {
    override val id: String = "preview.renderer"
    override val name: String = "预览模块"
    override val version: String = "1.0.0"
    override val source: ModuleSource = ModuleSource.BUILTIN
    override val settings: List<ModuleSetting> = listOf(
        ModuleSetting(key = "echo", title = "回显日志", defaultValue = "true", summary = "自检时写一行日志"),
        ModuleSetting(key = "greeting", title = "问候语", type = ModuleSettingType.TEXT, defaultValue = "hello"),
        ModuleSetting(
            key = "mode",
            title = "自检强度",
            type = ModuleSettingType.CHOICE,
            defaultValue = "标准",
            options = listOf("轻量", "标准", "详细")
        ),
    )
    override val render: ModuleRenderSpec = ModuleRenderSpec(title = "预览模块", supported = false)
}

@Preview(name = "声明式渲染器 · 浅色", showBackground = true)
@Preview(
    name = "声明式渲染器 · 深色",
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun ModuleDeclarativeRendererPreview() {
    DualLinkTheme(dynamicColor = false) {
        Column(Modifier.padding(12.dp)) {
            ModuleDeclarativeRenderer(
                module = PreviewRendererModule,
                values = mapOf("echo" to "false", "greeting" to "hi", "mode" to "标准"),
                enabled = true,
                onSettingChange = { _, _ -> }
            )
        }
    }
}
