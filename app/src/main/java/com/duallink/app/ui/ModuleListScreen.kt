package com.duallink.app.ui

import android.content.res.Configuration
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.duallink.app.module.DualLinkModule
import com.duallink.app.module.GuardConfirm
import com.duallink.app.module.GuardPolicy
import com.duallink.app.module.ModuleRegistry
import com.duallink.app.module.ModuleRenderSpec
import com.duallink.app.module.ModuleSetting
import com.duallink.app.module.ModuleSource
import com.duallink.app.ui.theme.DualLinkTheme

/**
 * 模块列表页（模块化方案 §4 P-1）。
 *
 * 数据源是 [ModuleRegistry.all]：模块清单每次进页现场重建，盘上不存清单，
 * 所以这里不做任何缓存，卸载过的模块不会残留在列表里。
 *
 * 开关只管「这个模块收不收帧」（Prefs 的停用集合），**不删任何设置**——
 * 停用再启用，之前填的设置原样还在。
 */
@Composable
fun ModuleListScreen(
    onOpenModule: (String, Rect) -> Unit,
    modifier: Modifier = Modifier,
    refreshKey: Any? = null,
) {
    val ctx = LocalContext.current
    // 每次进入本页重新取一次清单与启用状态：从详情页返回时也能拿到最新值。
    // 详情页是盖在本页上面的，列表不会因为进出详情而重建，所以由调用方给 [refreshKey]，
    // 详情关闭时换一次值，这里跟着重读注册表。
    val modules = remember(refreshKey) { ModuleRegistry.all() }
    val enabledMap = remember(refreshKey) {
        mutableStateMapOf<String, Boolean>().apply {
            modules.forEach { put(it.id, ModuleRegistry.isEnabled(ctx, it.id)) }
        }
    }

    val pendingRequest by GuardConfirm.pending.collectAsState()
    var guardMsg by remember { mutableStateOf("") }
    val pendingHere = pendingRequest?.moduleId?.let { id -> modules.any { it.id == id } } == true
    val note = if (pendingHere && pendingRequest != null) {
        "等待对端确认：${pendingRequest!!.summary}…"
    } else {
        guardMsg
    }
    ModuleListContent(
        modules = modules,
        isEnabled = { id -> enabledMap[id] ?: true },
        onToggle = { module, enabled ->
            if (!enabled && GuardPolicy.requiresDisableConfirm(module.id)) {
                // 从列表停用找手机 / 防丢报警：同样要先经对端确认
                guardMsg = ""
                GuardConfirm.requestDisable(ctx, module.id) { ok, msg ->
                    if (ok) enabledMap[module.id] = false
                    guardMsg = msg
                }
            } else {
                ModuleRegistry.setEnabled(ctx, module.id, enabled)
                enabledMap[module.id] = enabled
                guardMsg = ""
            }
        },
        onOpen = onOpenModule,
        note = note,
        pendingModuleId = if (pendingHere) pendingRequest?.moduleId else null,
        modifier = modifier
    )
}

/**
 * 列表主体。抽出来是为了 @Preview 能喂假数据——
 * 预览环境里注册表是空的，直接预览外层只会看到一句「暂无模块」。
 */
@Composable
private fun ModuleListContent(
    modules: List<DualLinkModule>,
    isEnabled: (String) -> Boolean,
    onToggle: (DualLinkModule, Boolean) -> Unit,
    onOpen: (String, Rect) -> Unit,
    note: String = "",
    pendingModuleId: String? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp)
            .padding(top = 38.dp, bottom = 12.dp)
    ) {
        Text("模块", style = MaterialTheme.typography.titleLarge)
        Text(
            "内置模块随 APK 一起发布；停用只是让模块不再收帧，不会删掉它的设置。",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (note.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(
                note,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.height(10.dp))
        if (modules.isEmpty()) {
            // 空态要说清「为什么空」和「以后怎么有」，否则用户会以为是加载失败
            Text(
                "当前没有任何模块注册。\n内置模块会在后续版本陆续加入，导入外部模块（P-2）当前版本尚未开放。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            return@Column
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(modules, key = { it.id }) { module ->
                ModuleRow(
                    module = module,
                    enabled = isEnabled(module.id),
                    busy = module.id == pendingModuleId,
                    onToggle = { onToggle(module, it) },
                    onOpen = { origin -> onOpen(module.id, origin) }
                )
            }
        }
    }
}

/**
 * 列表里的一行：点卡片进详情，点开关只切换收帧与否。
 *
 * 点开时把卡片在窗口里的位置一并带出去：详情页以这张卡片为起点长到整屏。
 */
@Composable
private fun ModuleRow(
    module: DualLinkModule,
    enabled: Boolean,
    busy: Boolean = false,
    onToggle: (Boolean) -> Unit,
    onOpen: (Rect) -> Unit,
) {
    var cardBounds by remember { mutableStateOf(Rect.Zero) }
    Card(
        Modifier
            .fillMaxWidth()
            .onGloballyPositioned { cardBounds = it.boundsInRoot() }
            .clickable { onOpen(cardBounds) }
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(module.name, style = MaterialTheme.typography.bodyMedium)
                Text(
                    "v${module.version} ｜ ${sourceLabel(module.source)} ｜ ${module.id}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!enabled) {
                    Text(
                        "已停用：不会收到任何帧",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            Switch(checked = enabled, enabled = !busy, onCheckedChange = onToggle)
        }
    }
}

/** 来源标签。P-2 的导入模块还没开放，这里先把 IMPORTED 的口径写死。 */
private fun sourceLabel(source: ModuleSource): String = when (source) {
    ModuleSource.BUILTIN -> "内置"
    ModuleSource.IMPORTED -> "导入"
}

/** 预览用假模块。 */
private object PreviewModule : DualLinkModule {
    override val id: String = "preview_module"
    override val name: String = "示例模块"
    override val version: String = "1.0.0"
    override val source: ModuleSource = ModuleSource.BUILTIN
    override val settings: List<ModuleSetting> = listOf(
        ModuleSetting(key = "switch_demo", title = "开关示例", defaultValue = "true")
    )
    override val render: ModuleRenderSpec = ModuleRenderSpec(title = "示例模块", supported = false)
}

@Preview(name = "模块列表 · 浅色", showBackground = true)
@Preview(name = "模块列表 · 深色", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ModuleListContentPreview() {
    var enabled by remember { mutableStateOf(true) }
    DualLinkTheme(dynamicColor = false) {
        ModuleListContent(
            modules = listOf(PreviewModule),
            isEnabled = { enabled },
            onToggle = { _, value -> enabled = value },
            onOpen = { _, _ -> }
        )
    }
}
