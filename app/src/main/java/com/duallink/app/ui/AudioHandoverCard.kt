package com.duallink.app.ui

import android.bluetooth.BluetoothProfile
import android.content.res.Configuration
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.duallink.app.audio.AudioBridge
import com.duallink.app.audio.AudioHandover
import com.duallink.app.link.LinkHub
import com.duallink.app.link.LinkState
import com.duallink.app.module.builtin.AudioModule
import com.duallink.app.ui.theme.DualLinkTheme
import kotlinx.coroutines.delay

/**
 * 「蓝牙耳机流转」操作卡（2026-12-27），插在「模块 → 蓝牙耳机流转」详情页里。
 *
 * 声明式设置渲染器只有开关 / 文本 / 单选，没有「按钮」；而「切到对端 / 拉到本机」是必须即时
 * 触发的动作，所以与「找手机」同款做法：宿主按模块 id 插入一张操作卡，模块本体保持纯逻辑。
 *
 * 卡片回答四件事：
 * 1. 当前状态（空闲 / 进行中 / 最近一次结果与失败原因），不用去翻日志；
 * 2. 本机已配对的音频设备与各自 A2DP / HFP 状态：
 *    - 当前 A2DP 已连接本机的耳机 → 按钮「把「X」切到对端」（本机是持有方，对端确认后接管）；
 *    - 当前未连接本机的耳机 → 按钮「把「X」拉到本机」（本机是接入方，向对端拉取，需对端确认）；
 * 3. 前置条件缺哪条（模块停用 / 开关未开 / 链路未连接 / 默认允许流转）直接写在卡上；
 * 4. 代理是异步回调的，卡片每秒刷新一次设备状态（同 M0 探针做法）。
 */
@Composable
fun AudioHandoverCard(enabled: Boolean, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val status by AudioHandover.status.collectAsState()
    var tick by remember { mutableStateOf(0) }
    var linkOk by remember { mutableStateOf(LinkHub.state == LinkState.CONNECTED) }
    var allowed by remember { mutableStateOf(AudioModule.handoverEnabled(ctx)) }
    var autoAccept by remember { mutableStateOf(AudioModule.autoAcceptEnabled(ctx)) }

    LaunchedEffect(Unit) {
        AudioBridge.connectProxies(ctx.applicationContext)
        while (true) {
            delay(1000)
            tick++
            linkOk = LinkHub.state == LinkState.CONNECTED
            allowed = AudioModule.handoverEnabled(ctx)
            autoAccept = AudioModule.autoAcceptEnabled(ctx)
        }
    }

    val devices = remember(tick) { AudioBridge.bondedAudioDevices(ctx) }
    val proxyStatus = remember(tick) { AudioBridge.proxyStatus() }

    AudioHandoverContent(
        moduleEnabled = enabled,
        allowed = allowed,
        autoAccept = autoAccept,
        linkOk = linkOk,
        busy = status.busy,
        statusText = status.text,
        statusError = status.error,
        proxyStatus = proxyStatus,
        devices = devices,
        onHandover = { d -> AudioHandover.startHandover(ctx, d.address) },
        onPull = { d -> AudioHandover.startPull(ctx, d.address) },
        modifier = modifier,
    )
}

/** 纯参数版操作卡：便于预览与界面测试，不依赖 Context / 蓝牙服务。 */
@Composable
private fun AudioHandoverContent(
    moduleEnabled: Boolean,
    allowed: Boolean,
    autoAccept: Boolean,
    linkOk: Boolean,
    busy: Boolean,
    statusText: String,
    statusError: Boolean,
    proxyStatus: String,
    devices: List<AudioBridge.AudioDevice>,
    onHandover: (AudioBridge.AudioDevice) -> Unit,
    onPull: (AudioBridge.AudioDevice) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("耳机流转", style = MaterialTheme.typography.titleSmall)
            Text(
                "本机连着的耳机可「切到对端」，对端连着的耳机可「拉到本机」：对端确认（或对端开启「默认允许流转」）后，" +
                    "持有耳机的那台断开、另一台主动连上。前提：耳机已与两台手机都完成系统蓝牙配对，两机都打开「允许耳机流转」并已连接。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                "蓝牙：$proxyStatus",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!moduleEnabled) {
                HintLine("模块已停用：先打开上方「启用模块」开关")
            } else if (!allowed) {
                HintLine("请先打开上方「允许耳机流转」开关（对端也要打开）")
            } else if (autoAccept) {
                HintLine("已开启「默认允许流转」：对端发来的接管请求会直接允许，不弹确认；关闭后再恢复确认", error = false)
            }
            if (statusText.isNotEmpty()) {
                Text(
                    statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (statusError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                )
            }
            if (devices.isEmpty()) {
                HintLine("本机没有已配对的音频设备（需先在两台手机的系统蓝牙里各自配对该耳机）")
            }
            devices.forEach { d ->
                HorizontalDivider()
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        d.name.ifBlank { "未命名设备" } + "（" + d.maskedMac + "）",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "A2DP：${AudioBridge.stateText(d.a2dpState)}｜HFP：${AudioBridge.stateText(d.hfpState)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    // 两个动作视觉区分（2026-12-27 用户反馈同色没辨识度，18:58 改空心，18:59 要求边框高亮）：
                    // 「切到对端」= 实心主色按钮（青）+ 向外箭头 →（耳机离开本机）；
                    // 「拉到本机」= 空心高亮描边按钮（第三色粉 2dp 边框 + 同色文字，禁用时回落灰色）+ 向内箭头 ←。
                    if (d.a2dpState == BluetoothProfile.STATE_CONNECTED) {
                        Button(
                            onClick = { onHandover(d) },
                            enabled = moduleEnabled && allowed && linkOk && !busy,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowForward,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "把「${d.name.ifBlank { "蓝牙耳机" }}」切到对端",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        val pullEnabled = moduleEnabled && allowed && linkOk && !busy
                        OutlinedButton(
                            onClick = { onPull(d) },
                            enabled = pullEnabled,
                            border = BorderStroke(
                                width = 2.dp,
                                color = if (pullEnabled) {
                                    MaterialTheme.colorScheme.tertiary
                                } else {
                                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                                },
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.tertiary,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "把「${d.name.ifBlank { "蓝牙耳机" }}」拉到本机",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            if (!linkOk) HintLine("需要先连接对端，才能发起耳机流转")
        }
    }
}

/** 卡片内的提示行（默认错误色，小字号；[error]=false 时用次要文字色）。 */
@Composable
private fun HintLine(text: String, error: Boolean = true) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall,
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/**
 * 主页「音乐控制」卡片里的耳机流转块（2026-12-27，按用户要求放在「控制方向」上方）。
 *
 * 出现条件：「模块启用 + 允许耳机流转开」且**有一端连着蓝牙耳机**——
 * - 本机 A2DP 已连的耳机 → 实心主色按钮「切到对端」（→）；
 * - 对端经 `/audio/state` 上报已连的耳机（且本机没连着同一副）→ 空心高亮描边按钮「拉到本机」（←）。
 * 两端都没连耳机时整块不出现、不占位。
 */
@Composable
fun HomeAudioHandoverBlock(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val status by AudioHandover.status.collectAsState()
    val peerEarphones by AudioHandover.peerEarphones.collectAsState()
    var tick by remember { mutableStateOf(0) }
    var linkOk by remember { mutableStateOf(LinkHub.state == LinkState.CONNECTED) }
    var allowed by remember { mutableStateOf(AudioModule.canHandover(ctx)) }

    LaunchedEffect(Unit) {
        AudioBridge.connectProxies(ctx.applicationContext)
        while (true) {
            delay(1000)
            tick++
            linkOk = LinkHub.state == LinkState.CONNECTED
            allowed = AudioModule.canHandover(ctx)
        }
    }
    val local = remember(tick, allowed) {
        if (allowed) {
            AudioBridge.bondedAudioDevices(ctx).filter { it.a2dpState == BluetoothProfile.STATE_CONNECTED }
        } else {
            emptyList()
        }
    }
    val peers = if (allowed) {
        peerEarphones.filter { p -> local.none { it.address.equals(p.address, ignoreCase = true) } }
    } else {
        emptyList()
    }
    if (!allowed) return
    if (local.isEmpty() && peers.isEmpty()) return

    HomeAudioHandoverContent(
        local = local,
        peers = peers,
        linkOk = linkOk,
        busy = status.busy,
        statusText = status.text,
        statusError = status.error,
        onHandover = { d -> AudioHandover.startHandover(ctx, d.address) },
        onPull = { p -> AudioHandover.startPull(ctx, p.address) },
        modifier = modifier,
    )
}

/** 纯参数版主页耳机流转块（便于预览，不依赖 Context / 蓝牙服务）。 */
@Composable
private fun HomeAudioHandoverContent(
    local: List<AudioBridge.AudioDevice>,
    peers: List<AudioHandover.PeerEarphone>,
    linkOk: Boolean,
    busy: Boolean,
    statusText: String,
    statusError: Boolean,
    onHandover: (AudioBridge.AudioDevice) -> Unit,
    onPull: (AudioHandover.PeerEarphone) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            "耳机流转",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        local.forEach { d ->
            Button(
                onClick = { onHandover(d) },
                enabled = linkOk && !busy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    "把「${d.name.ifBlank { "蓝牙耳机" }}」切到对端",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        peers.forEach { p ->
            val pullEnabled = linkOk && !busy
            OutlinedButton(
                onClick = { onPull(p) },
                enabled = pullEnabled,
                border = BorderStroke(
                    width = 2.dp,
                    color = if (pullEnabled) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                    },
                ),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.tertiary,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    "把「${p.name.ifBlank { "蓝牙耳机" }}」拉到本机",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (statusText.isNotEmpty()) {
            Text(
                statusText,
                style = MaterialTheme.typography.labelSmall,
                color = if (statusError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
            )
        }
        if (!linkOk) {
            HintLine("需要先连接对端，才能流转耳机")
        }
    }
}

@Preview(name = "主页耳机流转块 · 浅色", showBackground = true, widthDp = 360)
@Preview(name = "主页耳机流转块 · 深色", showBackground = true, widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun HomeAudioHandoverContentPreview() {
    DualLinkTheme(dynamicColor = false) {
        HomeAudioHandoverContent(
            local = listOf(
                AudioBridge.AudioDevice(
                    name = "MOONDROP PILL",
                    address = "25:02:13:00:00:00",
                    maskedMac = "25:02:13:••:••:••",
                    a2dpState = BluetoothProfile.STATE_CONNECTED,
                    hfpState = BluetoothProfile.STATE_CONNECTED,
                ),
            ),
            peers = listOf(AudioHandover.PeerEarphone("24:12:31:00:00:00", "Robin's Earphones")),
            linkOk = true,
            busy = false,
            statusText = "已完成：耳机「MOONDROP PILL」已切到对端（用时 2.3 秒）",
            statusError = false,
            onHandover = {},
            onPull = {},
        )
    }
}

@Preview(name = "耳机流转卡 · 浅色", showBackground = true, widthDp = 360)
@Preview(name = "耳机流转卡 · 深色", showBackground = true, widthDp = 360, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun AudioHandoverContentPreview() {
    DualLinkTheme(dynamicColor = false) {
        AudioHandoverContent(
            moduleEnabled = true,
            allowed = true,
            autoAccept = true,
            linkOk = true,
            busy = false,
            statusText = "已完成：耳机「MOONDROP PILL」已切到对端（用时 2.3 秒）",
            statusError = false,
            proxyStatus = "A2DP 代理=就绪｜HFP 代理=就绪",
            devices = listOf(
                AudioBridge.AudioDevice(
                    name = "MOONDROP PILL",
                    address = "25:02:13:00:00:00",
                    maskedMac = "25:02:13:••:••:••",
                    a2dpState = BluetoothProfile.STATE_CONNECTED,
                    hfpState = BluetoothProfile.STATE_CONNECTED,
                ),
                AudioBridge.AudioDevice(
                    name = "Robin's Earphones",
                    address = "24:12:31:00:00:00",
                    maskedMac = "24:12:31:••:••:••",
                    a2dpState = BluetoothProfile.STATE_DISCONNECTED,
                    hfpState = BluetoothProfile.STATE_DISCONNECTED,
                ),
            ),
            onHandover = {},
            onPull = {},
        )
    }
}
