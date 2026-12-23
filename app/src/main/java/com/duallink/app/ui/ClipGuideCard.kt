package com.duallink.app.ui

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.duallink.app.clip.ClipTileGuide
import com.duallink.app.ui.theme.DualLinkTheme

/**
 * 「剪贴板同步」的快捷设置磁贴引导卡，插在「模块 → 剪贴板同步」详情页，
 * 与 [FindActionCard] 同一个位置（基本信息之后、模块设置之前）。
 *
 * 为什么放这里：剪贴板模块的主入口就是下拉面板里的「同步剪贴板」磁贴，
 * 但系统不会主动把它摆到面板上，用户装完 App、打开模块，面板里找不到入口就卡住了。
 * 这里给两件事：Android 13+ 一键让系统弹添加确认；所有版本都列出面板编辑的手动步骤。
 * 加不了磁贴也不影响用：常驻通知里的「发送剪贴板」按钮是备用入口，卡片里一并说清。
 */
@Composable
fun ClipGuideCard(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var note by remember { mutableStateOf("") }
    ClipGuideContent(
        oneTap = ClipTileGuide.canOneTap(),
        note = note,
        onAdd = {
            val started = ClipTileGuide.requestAdd(ctx) { code ->
                note = ClipTileGuide.resultMessage(code)
            }
            if (!started) {
                // 没发出请求（取不到 StatusBarManager / 调用抛异常）同样引导走手动步骤
                note = "系统没有响应添加请求，按下面的步骤手动加一下"
            }
        },
        modifier = modifier,
    )
}

/** 纯参数版引导卡，便于预览。 */
@Composable
private fun ClipGuideContent(
    oneTap: Boolean,
    note: String,
    onAdd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("快捷设置磁贴", style = MaterialTheme.typography.titleSmall)
            Text(
                "把「同步剪贴板」加到下拉快捷面板：复制好文字，下拉面板点一下就能发到对端。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (oneTap) {
                FilledTonalButton(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
                    Text("一键添加到快捷设置")
                }
            }
            Text(
                "手动添加：下拉快捷面板 → 点编辑（铅笔）→ 找到「同步剪贴板」拖进面板 → 完成。" +
                    "面板底部找不到编辑按钮的机型，可以在系统设置里搜「快捷设置」编辑。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "加不进磁贴也不影响用：常驻通知里的「发送剪贴板」按钮同样能发（可在下方模块设置里控制显示）。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (note.isNotEmpty()) {
                Text(
                    note,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Preview(name = "剪贴板磁贴引导 · 可一键添加", showBackground = true)
@Composable
private fun ClipGuideCardPreview() {
    DualLinkTheme(dynamicColor = false) {
        ClipGuideContent(
            oneTap = true,
            note = "已添加到快捷设置面板：下拉面板点「同步剪贴板」就能发",
            onAdd = {},
        )
    }
}

@Preview(
    name = "剪贴板磁贴引导 · 老系统手动步骤 · 深色",
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun ClipGuideCardLegacyPreview() {
    DualLinkTheme(dynamicColor = false) {
        ClipGuideContent(oneTap = false, note = "", onAdd = {})
    }
}
