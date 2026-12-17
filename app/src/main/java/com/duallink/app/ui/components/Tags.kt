package com.duallink.app.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.duallink.app.ui.theme.DualLinkTheme
import com.duallink.app.ui.theme.LocalArt

/** 状态标签的语气，决定容器与文字用哪组 M3 角色色。 */
enum class TagTone { NEUTRAL, POSITIVE, WARNING, ERROR }

/**
 * 状态标签：把「已豁免 / 未豁免」「双向 / 单向」这类一行状态文字收成小胶囊。
 *
 * 改造前这些状态是散落的彩色小字，和正文混在一起分不出层级；这里统一成容器 + 文字的
 * 双色组合，颜色只用 M3 角色色，不写死色值。需要带呼吸圆点的链路状态请继续用
 * [LinkStatusPill]，本组件只管静态标签。
 *
 * 美术模块开启时容器改成半透明层，文字色不动——标签是状态文字，可读性优先。
 */
@Composable
fun StatusTag(
    text: String,
    tone: TagTone = TagTone.NEUTRAL,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val (container, content) = when (tone) {
        TagTone.NEUTRAL -> scheme.surfaceContainerHighest to scheme.onSurfaceVariant
        TagTone.POSITIVE -> scheme.primaryContainer to scheme.onPrimaryContainer
        TagTone.WARNING -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        TagTone.ERROR -> scheme.errorContainer to scheme.onErrorContainer
    }
    Surface(
        modifier = modifier,
        color = if (LocalArt.current.enabled) container.copy(alpha = 0.8f) else container,
        contentColor = content,
        shape = RoundedCornerShape(percent = 50),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Preview(name = "状态标签 · 浅色", showBackground = true)
@Preview(name = "状态标签 · 深色", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun StatusTagPreview() {
    DualLinkTheme(dynamicColor = false) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            StatusTag("内置", TagTone.NEUTRAL)
            StatusTag("已豁免", TagTone.POSITIVE)
            StatusTag("由对端同步", TagTone.WARNING)
            StatusTag("未授权", TagTone.ERROR)
        }
    }
}
