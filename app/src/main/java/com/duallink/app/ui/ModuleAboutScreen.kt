package com.duallink.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.duallink.app.module.ModuleAbout
import com.duallink.app.module.ModuleAboutSection
import com.duallink.app.ui.theme.DualLinkTheme

/**
 * 模块使用说明页。
 *
 * 文案全部来自模块自己的 [ModuleAbout] 声明，宿主只负责排版：
 * 说明写什么、写到多细，是模块实现的事；宿主不替模块编故事，也不把说明硬编码进 UI。
 *
 * 返回走 [onBack]，由调用方决定回到详情页还是列表页——本页不自己弹栈。
 */
@Composable
fun ModuleAboutScreen(
    moduleName: String,
    about: ModuleAbout,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 系统返回键先退说明页，而不是直接退回模块列表：否则用户按返回会「跳过」详情页
    BackHandler(onBack = onBack)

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
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回模块详情")
            }
            Column(Modifier.weight(1f)) {
                Text("使用说明", style = MaterialTheme.typography.titleMedium)
                Text(
                    moduleName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // 摘要单独成卡：一屏之内先说清「这东西干什么、有什么前提」，细节留给下面的分节
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(about.summary, style = MaterialTheme.typography.bodySmall)
            }
        }

        about.sections.forEach { section ->
            AboutSectionCard(section)
        }
    }
}

@Composable
private fun AboutSectionCard(section: ModuleAboutSection) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(section.title, style = MaterialTheme.typography.titleSmall)
            section.lines.forEach { line ->
                Text(
                    line,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// ---------------------------------------------------------------- 预览

@Preview(showBackground = true, widthDp = 360)
@Composable
private fun ModuleAboutScreenPreview() {
    val sample = ModuleAbout(
        summary = "把一台手机上复制的一段文字，手动送到另一台手机的剪贴板。",
        sections = listOf(
            ModuleAboutSection(
                title = "怎么用",
                lines = listOf("1. 两台设备先连上链路。", "2. 复制文字后点磁贴。", "3. 接收端确认后写入。"),
            ),
            ModuleAboutSection(
                title = "安全与隐私",
                lines = listOf("默认拦截疑似凭据内容。", "对端片段超过有效期直接丢弃。"),
            ),
        ),
    )
    DualLinkTheme {
        ModuleAboutScreen(moduleName = "示例模块", about = sample, onBack = {})
    }
}
