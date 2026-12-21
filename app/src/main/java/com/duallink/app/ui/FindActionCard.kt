package com.duallink.app.ui

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.duallink.app.module.builtin.FindModule
import com.duallink.app.ui.theme.DualLinkTheme

/**
 * 「找手机」快捷操作卡（#18），插在「模块 → 找手机」详情页的「基本信息」与「模块设置」之间。
 *
 * 为什么宿主单独给这一个模块画操作卡：模块化框架的设置声明只有 SWITCH / TEXT / CHOICE，
 * 没有「按钮」类型；而「让对端响铃」是必须即时触发的动作，不可能塞进设置项。
 * 宿主直接引用内置模块 [FindModule] 的公开入口（与主页 [BatteryBoardCard] 同款做法），
 * 模块本身保持纯逻辑、不碰 UI。
 *
 * 卡内三件事：
 * 1. 本机正在被找手机时显示醒目的「停止本机响铃」（不用翻通知栏）；
 * 2. 「让对端响铃 / 授权并响铃」与「停止响铃」；
 * 3. 操作结果（成功 / 未授权 / 链路未连接等）原样显示，点了没反应时不用去翻日志。
 */
@Composable
fun FindActionCard(enabled: Boolean, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val ringing by FindModule.ringing.collectAsState()
    var granted by remember { mutableStateOf(FindModule.hasRingGrant(ctx)) }
    var note by remember { mutableStateOf("") }

    FindActionContent(
        enabled = enabled,
        ringing = ringing,
        granted = granted,
        durationSeconds = FindModule.durationSeconds(ctx),
        note = note,
        onRing = {
            if (!granted) {
                FindModule.grantRing(ctx)
                granted = FindModule.hasRingGrant(ctx)
            }
            note = if (granted) FindModule.ringPeer(ctx) else "授权失败：没能写入「查找设备响铃」能力"
        },
        onStopPeer = { note = FindModule.stopPeer(ctx) },
        onStopLocal = { if (FindModule.stopLocal(ctx)) note = "已停止本机响铃" },
        modifier = modifier,
    )
}

/** 纯参数版操作卡，便于预览与界面测试。 */
@Composable
private fun FindActionContent(
    enabled: Boolean,
    ringing: Boolean,
    granted: Boolean,
    durationSeconds: Int,
    note: String,
    onRing: () -> Unit,
    onStopPeer: () -> Unit,
    onStopLocal: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("找手机", style = MaterialTheme.typography.titleSmall)
            Text(
                if (ringing) {
                    "本机正在响铃（对端发起了找手机），找到后点下方按钮停止"
                } else {
                    "让对端立即以闹钟通道强响铃 + 循环震动，静音也能听到；最长 $durationSeconds 秒后自动停止"
                },
                style = MaterialTheme.typography.labelSmall,
                color = if (ringing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (ringing) {
                Button(onClick = onStopLocal, modifier = Modifier.fillMaxWidth()) {
                    Text("停止本机响铃")
                }
                HorizontalDivider()
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (granted) {
                    Button(
                        onClick = onRing,
                        enabled = enabled,
                        modifier = Modifier.weight(1f),
                    ) { Text("让对端响铃") }
                } else {
                    FilledTonalButton(
                        onClick = onRing,
                        enabled = enabled,
                        modifier = Modifier.weight(1f),
                    ) { Text("授权并响铃") }
                }
                OutlinedButton(
                    onClick = onStopPeer,
                    enabled = enabled,
                    modifier = Modifier.weight(1f),
                ) { Text("停止对端响铃") }
            }

            if (!granted) {
                Text(
                    "首次使用需要授予能力「查找设备响铃」（也可在上方「能力授权」里单独打开）",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (note.isNotEmpty()) {
                Text(
                    note,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (!enabled) {
                Text(
                    "模块当前已停用：对端发来的响铃帧会被注册表丢弃",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

@Preview(name = "找手机操作卡 · 已授权", showBackground = true)
@Composable
private fun FindActionCardPreview() {
    DualLinkTheme(dynamicColor = false) {
        FindActionContent(
            enabled = true,
            ringing = false,
            granted = true,
            durationSeconds = 60,
            note = "已向对端发出响铃指令：最长 60 秒，找到后可点「停止响铃」",
            onRing = {},
            onStopPeer = {},
            onStopLocal = {},
        )
    }
}

@Preview(
    name = "找手机操作卡 · 本机响铃中 · 深色",
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun FindActionCardRingingPreview() {
    DualLinkTheme(dynamicColor = false) {
        FindActionContent(
            enabled = true,
            ringing = true,
            granted = false,
            durationSeconds = 30,
            note = "",
            onRing = {},
            onStopPeer = {},
            onStopLocal = {},
        )
    }
}
