package com.duallink.app.ui

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.duallink.app.module.builtin.BatteryModule
import com.duallink.app.module.builtin.BatterySnapshot
import com.duallink.app.module.builtin.PeerBattery
import com.duallink.app.ui.theme.ArtConfig
import com.duallink.app.ui.theme.DualLinkTheme
import com.duallink.app.ui.theme.energyBorder
import kotlinx.coroutines.delay

/**
 * 电量看板卡片（待办 #17）。
 *
 * 一块卡片同时回答三件事：本机现在多少电、对端多少电、这份对端数据有多新。
 * 数值来自两处：本机每 10s 读一次系统电量（顺带按「变了才推」把变化同步给对端），
 * 对端数值从 [BatteryModule.peer] 收帧写入的 StateFlow 里取。
 *
 * 卡片不自己拼帧、不碰 LinkSession：发帧统一走模块的 [BatteryModule.requestPeer]，
 * 这样授权、停用、日志脱敏都只有一处口径。
 */
@Composable
fun BatteryBoardCard(
    visibleState: State<Boolean> = mutableStateOf(true),
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val visible = visibleState.value
    val peerRaw by BatteryModule.peer.collectAsState()
    val noteRaw by BatteryModule.note.collectAsState()
    // 主页隐藏时这些值冻结：预渲染后卡片一直留在组合里，
    // 不冻结的话每 10s 的本机读数和对端推帧都会在隐藏页上重组
    val peer by remember { derivedStateOf { if (visible) peerRaw else null } }
    val note by remember { derivedStateOf { if (visible) noteRaw else "" } }
    var local by remember { mutableStateOf(BatteryModule.readLocal(ctx)) }
    var granted by remember { mutableStateOf(BatteryModule.hasReadGrant(ctx)) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }

    // 只在可见时轮询；切回主页立刻读一次
    LaunchedEffect(visible) {
        if (!visible) return@LaunchedEffect
        while (true) {
            local = BatteryModule.refresh(ctx)
            now = System.currentTimeMillis()
            delay(10_000)
        }
    }

    BatteryBoardContent(
        local = local,
        peer = peer,
        note = note,
        now = now,
        granted = granted,
        // 充电律动只在看得见时跑：隐藏页预渲染在组合里，空转动画会白白占帧
        pulse = visible,
        onRefresh = {
            // 未授权时这一下先补授权再请求：按钮文案写的是「授权并刷新」，
            // 就不能只弹一句「未授权」让用户自己再找地方点第二次。
            if (!granted) granted = BatteryModule.grantRead(ctx)
            BatteryModule.requestPeer(ctx)
            granted = BatteryModule.hasReadGrant(ctx)
            now = System.currentTimeMillis()
        },
        onGrant = {
            granted = BatteryModule.grantRead(ctx)
            if (granted) BatteryModule.requestPeer(ctx)
        },
        modifier = modifier,
    )
}

/**
 * 无状态内容体，方便预览与以后复用（模块详情页想内嵌同一块看板时不用改结构）。
 *
 * @param local 本机电量，null 表示还没读到
 * @param peer 对端电量与本机收到它的时刻，null 表示对端从未上报
 * @param note 最近一次手动操作的结论，空串表示无话可说
 * @param granted 是否已拿到「读取对端电量」授权
 * @param pulse 是否允许跑充电律动（页面看得见时才传 true）；美术模块关闭时它不起作用。
 *   任意一侧在充电时整张卡片的边线都在律动，哪一侧在充电，哪一侧的起伏更足。
 */
@Composable
fun BatteryBoardContent(
    local: BatterySnapshot?,
    peer: PeerBattery?,
    note: String,
    now: Long,
    granted: Boolean,
    onRefresh: () -> Unit,
    onGrant: () -> Unit,
    pulse: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val localCharging = local?.charging == true
    val peerCharging = peer?.snapshot?.charging == true
    val localWeight = if (localCharging) 1f else 0.12f
    val peerWeight = if (peerCharging) 1f else 0.12f
    val cardShape = CardDefaults.shape
    Card(
        modifier = modifier
            .fillMaxWidth()
            .energyBorder(
                // 两侧都不充时什么都不画；任意一侧在充电，整张看板的边线都在律动
                active = pulse && (localCharging || peerCharging),
                shape = cardShape,
                // 哪一侧在充电，哪一侧的起伏更足；没在充的那一侧只剩一点底光。
                // across 是这一点横向落在哪（0 左缘 ~ 1 右缘）：左右在上下边正中交界，
                // 交界处留一小段过渡，不在正中间切出硬边
                weight = { across ->
                    val leftness = ((0.56f - across) / 0.12f).coerceIn(0f, 1f)
                    localWeight * leftness + peerWeight * (1f - leftness)
                },
            )
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("电量看板", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (granted) "双向" else "单向（未授权）",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (granted) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MaterialTheme.colorScheme.tertiary
                    },
                )
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onRefresh) {
                    Text(if (granted) "刷新对端" else "授权并刷新")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                BatteryValue(
                    label = "本机",
                    snapshot = local,
                    hint = local?.let { BatteryModule.chargeLabel(it) } ?: "读不到电量",
                    modifier = Modifier.weight(1f),
                )
                BatteryValue(
                    label = "对端",
                    snapshot = peer?.snapshot,
                    hint = when {
                        peer == null -> "等待对端上报"
                        else -> "${BatteryModule.chargeLabel(peer.snapshot)} ｜ ${BatteryModule.ageLabel(peer.receivedAt, now)}"
                    },
                    modifier = Modifier.weight(1f),
                )
            }
            if (!granted) {
                Text(
                    text = "尚未授权「读取对端电量」：可点右上角一键授权，或到「模块」→「电量看板」里单独开关。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = onGrant) { Text("授予读取对端电量") }
            }
            if (note.isNotEmpty()) {
                Text(
                    text = note,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 单侧电量：大号百分比 + 一行状态。读不到时画「—」而不是 0%。
 *
 * 哪一侧在充电，那一侧的起伏就更足（美术模块开启且「能量发光」打开时才画）：
 * 充电是「正在进能量」，整张卡片的边线都在律动，内容区不发光。
 */
@Composable
private fun BatteryValue(
    label: String,
    snapshot: BatterySnapshot?,
    hint: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = BatteryModule.levelText(snapshot),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = hint,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Preview(name = "电量看板 · 已授权", showBackground = true)
@Composable
private fun BatteryBoardContentPreview() {
    val now = 1_700_000_100_000L
    DualLinkTheme {
        BatteryBoardContent(
            local = BatterySnapshot(level = 82, charging = true, plugged = true, ts = now),
            peer = PeerBattery(
                snapshot = BatterySnapshot(level = 46, charging = false, plugged = false, ts = now),
                receivedAt = now - 42_000L,
            ),
            note = "已向对端请求电量",
            now = now,
            granted = true,
            onRefresh = {},
            onGrant = {},
        )
    }
}

@Preview(
    name = "电量看板 · 未授权 · 深色",
    showBackground = true,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun BatteryBoardContentPreviewUngranted() {
    DualLinkTheme {
        BatteryBoardContent(
            local = BatterySnapshot(level = 15, charging = false, plugged = false, ts = 0L),
            peer = null,
            note = "",
            now = 0L,
            granted = false,
            onRefresh = {},
            onGrant = {},
        )
    }
}

@Preview(name = "电量看板 · 美术模块开启 · 本机充电", showBackground = true)
@Composable
private fun BatteryBoardContentArtPreview() {
    val now = 1_700_000_100_000L
    DualLinkTheme(dynamicColor = false, art = ArtConfig(enabled = true)) {
        BatteryBoardContent(
            local = BatterySnapshot(level = 82, charging = true, plugged = true, ts = now),
            peer = PeerBattery(
                snapshot = BatterySnapshot(level = 46, charging = false, plugged = false, ts = now),
                receivedAt = now - 42_000L,
            ),
            note = "",
            now = now,
            granted = true,
            onRefresh = {},
            onGrant = {},
        )
    }
}
