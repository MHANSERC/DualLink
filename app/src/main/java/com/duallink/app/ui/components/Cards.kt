package com.duallink.app.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.duallink.app.R
import com.duallink.app.ui.theme.DualLinkTheme
import com.duallink.app.ui.theme.Spacing

/**
 * 全应用统一的分区卡片。
 *
 * 改造前每张卡都是手写的 `Card { Column(padding 12dp) { Text(标题, labelLarge) … } }`，
 * 标题字号、图标、容器色、圆角全靠各处自觉。这里把「标题行 + 内容区」收成一个组件：
 * - 容器用 surfaceContainerLow（灰阶框架），形状跟 [MaterialTheme.shapes] 走；
 * - 标题行 = 图标（可选）+ 标题 + 副标题（可选）+ 右侧槽位（状态胶囊 / 开关）；
 * - 图标用 onSurfaceVariant 保持安静，energy 只留给链路状态与主按钮。
 *
 * 只管外观，启用条件、点击行为全部由调用方传入。
 *
 * @param icon 标题左侧图标；core 图标用 `rememberVectorPainter(Icons.Filled.X)`，自绘图标用 `painterResource`
 * @param trailing 标题行右侧槽位，传 `null` 表示标题独占一行
 */
@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    icon: Painter? = null,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
    ) {
        Column(
            modifier = Modifier.padding(Spacing.card),
            verticalArrangement = Arrangement.spacedBy(Spacing.inner),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) {
                    Icon(
                        painter = icon,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(Spacing.iconText))
                }
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium)
                    if (subtitle != null) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                trailing?.invoke()
            }
            content()
        }
    }
}

@Preview(name = "分区卡片 · 浅色", showBackground = true)
@Preview(name = "分区卡片 · 深色", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SectionCardPreview() {
    DualLinkTheme(dynamicColor = false) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionCard(
                title = "连接",
                icon = painterResource(R.drawable.ic_link),
                trailing = { StatusTag("已连接", TagTone.POSITIVE) },
            ) {
                Text("标题行右侧放状态标签。", style = MaterialTheme.typography.bodySmall)
            }
            SectionCard(
                title = "通知镜像",
                subtitle = "① 总开关",
                icon = painterResource(R.drawable.ic_apps),
                trailing = {
                    var checked by remember { mutableStateOf(true) }
                    Switch(checked = checked, onCheckedChange = { checked = it })
                },
            ) {
                Text("标题行右侧放开关，内容区放方向与单方向开关。", style = MaterialTheme.typography.bodySmall)
                StatusTag("由对端同步", TagTone.WARNING)
            }
            SectionCard(title = "没有图标与副标题的卡片") {
                Text("内容区自己排版，间距由本组件统一给。", style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
