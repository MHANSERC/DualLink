package com.duallink.app.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.duallink.app.prefs.Prefs.notifWhitelist
import com.duallink.app.prefs.Prefs.notifWhitelistEnabled
import java.util.Locale

/**
 * 「消息同步应用」页（v1.1-beta5）：选择哪些应用的通知才镜像到对端。
 *
 * 几个刻意的取舍：
 *
 * 1. **即时写入，不做「保存」按钮**。这个页面没有"草稿"概念，勾了就生效，
 *    多一步确认只会让用户怀疑自己刚才那一下到底算不算数。
 *
 * 2. **总开关默认关闭**（见 [notifWhitelistEnabled]）：老用户升级后仍是全量镜像，
 *    不会因为一次升级突然收不到通知。
 *
 * 3. **开关打开但一个都没选 = 一条都不同步**。这是字面语义，也最可预期；
 *    界面顶部会明确提示，不让人在"以为在同步"的状态下空等。
 *
 * 4. 应用列表**只列可启动应用**（MAIN + LAUNCHER）：通知监听器理论上能抓到服务类
 *    包名，但用户根本没法在界面上指认它们，列出来只会变成噪音。
 *    查询依赖 AndroidManifest.xml 里的 `<queries>` 声明（Android 11+ 包可见性），
 *    否则 queryIntentActivities 返回空列表。
 */
@Composable
fun NotifWhitelistScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current

    // 本机可启动应用。包可见性由 Manifest 的 <queries> 保障，这里查一次就够。
    val apps = remember { loadLaunchableApps(ctx) }

    var enabled by remember { mutableStateOf(ctx.notifWhitelistEnabled) }
    var selected by remember { mutableStateOf(ctx.notifWhitelist) }
    var query by remember { mutableStateOf("") }

    val keyword = query.trim()
    // 已选排前面，其余按应用名排序；排序在这里做而不是原地 sort，避免和过滤互相干扰
    val visible = remember(keyword, apps, selected) {
        apps.asSequence()
            .filter {
                keyword.isEmpty() ||
                    it.label.contains(keyword, ignoreCase = true) ||
                    it.pkg.contains(keyword, ignoreCase = true)
            }
            .sortedWith(
                compareByDescending<AppEntry> { it.pkg in selected }
                    .thenBy { it.label.lowercase(Locale.getDefault()) }
            )
            .toList()
    }

    // 勾一下立刻落盘：切换与写入是同一件事，不存中间态
    val toggle: (String) -> Unit = { pkg ->
        val next = if (pkg in selected) selected - pkg else selected + pkg
        selected = next
        ctx.notifWhitelist = next
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp)
            .padding(top = 38.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("消息同步应用", style = MaterialTheme.typography.titleLarge)
            // 右上角返回用图标按钮（M3 标准模式），省出一行宽度
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
        }
        Text(
            "只有勾选的应用，通知才会镜像到另一台手机；本机通知栏不受影响。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // ---------------- 总开关 ----------------
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("仅同步所选应用", style = MaterialTheme.typography.labelLarge)
                        Text(
                            if (enabled) "已选 ${selected.size} 个应用"
                            else "已关闭：当前同步全部应用的通知",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = enabled,
                        onCheckedChange = {
                            enabled = it
                            ctx.notifWhitelistEnabled = it
                        }
                    )
                }
                if (enabled && selected.isEmpty()) {
                    // 空名单 = 一条都不同步。这是最容易误判成"坏了"的状态，必须说清楚。
                    Text(
                        "注意：还没有选任何应用，当前不会同步任何通知",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        // ---------------- 搜索 + 批量操作 ----------------
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("搜索应用名或包名", fontSize = 12.sp) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilledTonalButton(
                onClick = {
                    // 全选作用于"当前可见"的应用：搜索过再全选，不会把关掉的应用偷偷加回来
                    val next = selected + visible.map { it.pkg }
                    selected = next
                    ctx.notifWhitelist = next
                },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Filled.Done, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("全选")
            }

            OutlinedButton(
                onClick = {
                    selected = emptySet()
                    ctx.notifWhitelist = emptySet()
                },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("清空")
            }

            Text(
                "共 ${visible.size} 个",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        HorizontalDivider()

        // ---------------- 应用列表 ----------------
        if (apps.isEmpty()) {
            // 表里空只可能是包可见性没生效，不是"本机没有应用"
            Text(
                "读不到已安装应用列表。请确认系统版本与包可见性声明（AndroidManifest 的 <queries>）。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }

        LazyColumn(modifier = Modifier.weight(1f)) {
            items(visible, key = { it.pkg }) { app ->
                AppRow(
                    app = app,
                    checked = app.pkg in selected,
                    onToggle = { toggle(app.pkg) }
                )
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun AppRow(app: AppEntry, checked: Boolean, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle)
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        AppIcon(app.pkg)
        Column(Modifier.weight(1f)) {
            Text(app.label, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            Text(
                app.pkg,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
        // 整行都可点，开关只做显示（onCheckedChange = null），避免点开关时双触发
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** 应用图标。取不到图标（个别 ROM 会抛）就留白，不影响勾选。 */
@Composable
private fun AppIcon(pkg: String) {
    val ctx = LocalContext.current
    val bmp = remember(pkg) {
        runCatching {
            ctx.packageManager.getApplicationIcon(pkg).toBitmap(96, 96).asImageBitmap()
        }.getOrNull()
    }
    if (bmp != null) {
        Image(bitmap = bmp, contentDescription = null, modifier = Modifier.size(36.dp))
    } else {
        Spacer(Modifier.size(36.dp))
    }
}

internal data class AppEntry(val pkg: String, val label: String)

/**
 * 列出本机可启动应用（去重到包级，排除本应用自身）。
 *
 * queryIntentActivities 在 targetSdk >= 30 上受包可见性限制：AndroidManifest 里必须有
 * `<intent><action MAIN /><category LAUNCHER /></intent>` 的 `<queries>` 声明，否则返回空。
 *
 * 除「消息同步应用」页外，「唤醒对端音乐软件」的应用选择弹窗也复用这份列表（2026-12-27）。
 */
internal fun loadLaunchableApps(ctx: Context): List<AppEntry> {
    val pm = ctx.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val resolved = runCatching { pm.queryIntentActivities(intent, 0) }.getOrDefault(emptyList())

    val seen = HashSet<String>()
    val out = ArrayList<AppEntry>()
    resolved.forEach { ri ->
        val pkg = ri.activityInfo?.applicationInfo?.packageName
            ?: ri.activityInfo?.packageName
            ?: return@forEach
        // 自己排除掉：本应用的通知本来就靠包名防环跳过，列出来只会让人白勾
        if (pkg == ctx.packageName) return@forEach
        if (!seen.add(pkg)) return@forEach
        val label = runCatching {
            pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
        }.getOrDefault(pkg)
        out.add(AppEntry(pkg, label))
    }
    return out.sortedBy { it.label.lowercase(Locale.getDefault()) }
}
