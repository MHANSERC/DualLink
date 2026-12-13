package com.duallink.app

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.duallink.app.diag.CompatReport
import com.duallink.app.link.LinkHub
import com.duallink.app.link.LinkService
import com.duallink.app.link.LinkState
import com.duallink.app.m0.hasBtPermissions
import com.duallink.app.m0.requiredBtPermissions
import com.duallink.app.m0.safeName
import com.duallink.app.model.MediaPreset
import com.duallink.app.model.MirrorPreset
import com.duallink.app.model.Role
import com.duallink.app.model.mayControlPeer
import com.duallink.app.model.mediaSwitchesToPreset
import com.duallink.app.model.switchesToPreset
import com.duallink.app.prefs.Prefs
import com.duallink.app.prefs.Prefs.DIRECTION_SOURCE_PEER
import com.duallink.app.prefs.Prefs.directionOverridden
import com.duallink.app.prefs.Prefs.directionSource
import com.duallink.app.prefs.Prefs.mediaDirectionOverridden
import com.duallink.app.prefs.Prefs.mediaDirectionSource
import com.duallink.app.prefs.Prefs.mediaEnabled
import com.duallink.app.prefs.Prefs.mediaPreset
import com.duallink.app.prefs.Prefs.mirrorEnabled
import com.duallink.app.prefs.Prefs.mirrorPreset
import com.duallink.app.prefs.Prefs.notifHaptic
import com.duallink.app.prefs.Prefs.trustedPeerIds
import com.duallink.app.prefs.Prefs.peerNames
import com.duallink.app.prefs.Prefs.notifWhitelist
import com.duallink.app.prefs.Prefs.notifWhitelistEnabled
import com.duallink.app.prefs.Prefs.primaryControlsSecondary
import com.duallink.app.prefs.Prefs.primaryToSecondary
import com.duallink.app.prefs.Prefs.role
import com.duallink.app.rom.RomGuide
import com.duallink.app.prefs.Prefs.autoConnect
import com.duallink.app.prefs.Prefs.lastPeerMac
import com.duallink.app.prefs.Prefs.secondaryControlsPrimary
import com.duallink.app.prefs.Prefs.secondaryToPrimary
import com.duallink.app.notif.NotifGuard
import com.duallink.app.notif.NotifListenerService
import com.duallink.app.prefs.Prefs.startPermissionDone
import com.duallink.app.module.ModuleRegistry
import com.duallink.app.module.ModuleSettings
import com.duallink.app.module.builtin.BatteryModule
import com.duallink.app.ui.BatteryBoardCard
import com.duallink.app.ui.ModuleDetailScreen
import com.duallink.app.ui.ModuleListScreen
import com.duallink.app.ui.NotifWhitelistScreen
import com.duallink.app.ui.components.ConnectionActionRow
import com.duallink.app.ui.components.LinkStatusPill
import com.duallink.app.ui.components.MediaTransportRow
import com.duallink.app.ui.components.SegmentedChoiceRow
import com.duallink.app.ui.StartPermissionScreen
import com.duallink.app.ui.theme.DualLinkTheme
import com.duallink.proto.MediaAction
import com.duallink.proto.MediaState
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {

    /**
     * v1.1-beta7：通知监听器绑定自愈的自动触发点。
     *
     * 备用机（ColorOS 移植包）上授权链三层齐全，但 AMS 从未完成 bind（ServiceRecord.app=null），
     * instance 永远为 null，只能靠 App 侧主动 requestRebind 推一下。
     * 只在「权限已授予 + 还没连上」时触发，且 requestRebind 内部有 30s 节流，
     * 前后台频繁切换不会形成死循环或刷屏。
     */
    override fun onResume() {
        super.onResume()
        if (Prefs.isNotificationAccessGranted(this) && !NotifListenerService.hasInstance()) {
            NotifListenerService.requestRebind(this, "onResume")
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleDebugInject(intent)
    }

    /**
     * 【仅调试】#36 注入触发口。
     *
     * LinkService 未 exported，adb shell 无法直接 startservice，所以由 Activity 转一次命令；
     * 真正的开关在服务侧（debuggable 判定），release 构建即使收到这个 Intent 也只会打一行忽略日志。
     *
     * 用法：adb shell am start -a debug_inject --es kind valid -n com.duallink.app/.MainActivity
     */
    private fun handleDebugInject(intent: Intent?) {
        if (intent?.action != LinkService.ACTION_DEBUG_INJECT) return
        val kind = intent.getStringExtra(LinkService.EXTRA_KIND).orEmpty()
        val cmd = Intent(this, LinkService::class.java)
            .setAction(LinkService.ACTION_DEBUG_INJECT)
            .putExtra(LinkService.EXTRA_KIND, kind)
        // 服务此刻已在前台运行（链路在跑），直接投递命令不会触发后台启动限制
        startService(cmd)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        LinkHub.init(this)
        handleDebugInject(intent)
        setContent {
            DualLinkTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val appCtx = LocalContext.current
                    // 首启分支：没走过「开始界面」就先处理「附近的设备」权限，免得进了主页
                    // 才发现扫描不到对端。注意 MirrorScreen 内部行为（含 LinkService.ensureRunning）
                    // 一点没动，这里只做入口切换。
                    var startDone by remember { mutableStateOf(appCtx.startPermissionDone) }
                    // 消息同步白名单页（v1.1-beta5）：整机只有「开始界面 / 主页 / 白名单」三页，
                    // 用 Compose 状态切换就够了，不为了这点导航引入 Navigation 库。
                    var whitelistOpen by remember { mutableStateOf(false) }
                    // 屏幕切换只做淡入淡出（方案 §6.5：工具型 App 不给方向暗示）
                    val screen = when {
                        !startDone -> 0
                        whitelistOpen -> 1
                        else -> 2
                    }
                    // transitionSpec 不是 @Composable 作用域，spec 先在组合里取出来
                    val screenEffects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
                    AnimatedContent(
                        targetState = screen,
                        transitionSpec = {
                            fadeIn(animationSpec = screenEffects) togetherWith
                                fadeOut(animationSpec = screenEffects)
                        },
                        label = "screen-switch",
                    ) { target ->
                        when (target) {
                            0 -> StartPermissionScreen(
                                onDone = {
                                    appCtx.startPermissionDone = true
                                    startDone = true
                                }
                            )

                            1 -> NotifWhitelistScreen(onBack = { whitelistOpen = false })

                            else -> MirrorScreen(
                                // 主页「打开权限引导」：把首启标记复位再切回开始界面，
                                // 保证「稍后设置」之后随时能重新进引导
                                onOpenPermissionGuide = {
                                    appCtx.startPermissionDone = false
                                    startDone = false
                                },
                                onOpenWhitelist = { whitelistOpen = true }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun MirrorScreen(
    onOpenPermissionGuide: () -> Unit = {},
    onOpenWhitelist: () -> Unit = {}
) {
    val ctx = LocalContext.current
    val main = remember { Handler(Looper.getMainLooper()) }
    val adapter = remember { ctx.getSystemService(BluetoothManager::class.java)?.adapter }

    val logs = remember { mutableStateListOf<String>().apply { addAll(LinkHub.logSnapshot()) } }

    var linkState by remember { mutableStateOf(LinkHub.state) }
    var granted by remember { mutableStateOf(hasBtPermissions(ctx)) }
    var notifAccess by remember { mutableStateOf(Prefs.isNotificationAccessGranted(ctx)) }
    var devices by remember { mutableStateOf(emptyList<BluetoothDevice>()) }
    var selected by remember { mutableStateOf<BluetoothDevice?>(null) }

    var myRole by remember { mutableStateOf(ctx.role) }
    var mirror by remember { mutableStateOf(ctx.mirrorEnabled) }
    var preset by remember { mutableStateOf(ctx.mirrorPreset) }
    var p2s by remember { mutableStateOf(ctx.primaryToSecondary) }
    var s2p by remember { mutableStateOf(ctx.secondaryToPrimary) }

    // 方向配置的来源（K-03 / K-04）：对端同步下来的方向必须标出来，
    // 否则用户会以为这套方向是自己设的。
    var dirSource by remember { mutableStateOf(ctx.directionSource) }
    var mediaDirSource by remember { mutableStateOf(ctx.mediaDirectionSource) }
    // 收到镜像通知时本机是否震动（本机意愿，不同步对端）
    var haptic by remember { mutableStateOf(ctx.notifHaptic) }
    // 消息同步白名单状态（v1.1-beta5）：只用于主页卡片显示，由下面的轮询刷新
    var wlEnabled by remember { mutableStateOf(ctx.notifWhitelistEnabled) }
    var wlCount by remember { mutableStateOf(ctx.notifWhitelist.size) }
    // 已信任对端（K-01 应用层准入）：只报数量用户认不出绑的是哪台，连设备名一起拿
    var trustedIds by remember { mutableStateOf(ctx.trustedPeerIds) }
    var trustedNames by remember { mutableStateOf(ctx.peerNames) }
    var postNotifOk by remember { mutableStateOf(postNotificationsGranted(ctx)) }
    var listenerOk by remember { mutableStateOf(LinkHub.listenerConnected) }
    // v1.1-beta7：监听器「授权在、实例为 null」= 假在线。状态判定只看实例是否为空，
    // 不用权限查询糊弄——备用机权限查询永远返回已授予，但监听器根本没绑上。
    var listenerAlive by remember { mutableStateOf(NotifListenerService.hasInstance()) }
    var rebindMsg by remember { mutableStateOf("") }
    var rebindSeq by remember { mutableStateOf(0) }
    // v1.1-beta8（阶段一第 3 项）：守护模块的后台自愈计数。
    // 卡片要能如实回答「自动重试过几次、现在是不是还在被拦」，否则用户只看到一句
    // 「授权已给但没绑定」，除了干等没有别的判断依据。
    var guardAttempts by remember { mutableStateOf(NotifGuard.attempts) }
    var guardFailures by remember { mutableStateOf(NotifGuard.consecutiveFailures) }
    // v1.1-beta8（阶段三 #9）：真活判据。授权位和实例都在也可能收不到通知，
    // 这里展示「连接探针 + 最近一次通知回调时间」得到的结论。
    var freshness by remember { mutableStateOf(NotifGuard.freshness(ctx)) }
    var freshnessText by remember { mutableStateOf(NotifGuard.label(NotifGuard.freshness(ctx))) }
    LaunchedEffect(Unit) {
        var round = 0
        while (true) {
            listenerAlive = NotifListenerService.hasInstance()
            guardAttempts = NotifGuard.attempts
            guardFailures = NotifGuard.consecutiveFailures
            // 探针要跨进程读系统通知列表，1.2s 一次太密；每 4 轮（约 5s）刷新一回足够
            if (round % 4 == 0) {
                val f = NotifGuard.freshness(ctx)
                freshness = f
                freshnessText = NotifGuard.label(f)
                // 信任列表与对端设备名是握手时在链路线程里写的，这里跟上，
                // 否则刚绑完还显示「尚未绑定」、名字也要等重进页面才出现
                trustedIds = ctx.trustedPeerIds
                trustedNames = ctx.peerNames
            }
            round += 1
            delay(1200)
        }
    }
    LaunchedEffect(rebindSeq) {
        if (rebindSeq == 0) return@LaunchedEffect
        delay(2200)
        if (NotifListenerService.hasInstance()) {
            rebindMsg = "已重新绑定，监听器在线"
            return@LaunchedEffect
        }
        // 实测系统 bind 完成有约 10s 延迟，先给「等待中」，6s 后再下结论，避免误报失败。
        rebindMsg = "已发出重绑请求，等待系统响应…"
        delay(6000)
        rebindMsg = if (NotifListenerService.hasInstance()) {
            "已重新绑定，监听器在线"
        } else {
            "仍未连上，请在系统设置中关闭再开启通知使用权，或允许自启动"
        }
    }
    var peerLine by remember { mutableStateOf("") }
    var rtt by remember { mutableStateOf(-1L) }
    var batteryOk by remember { mutableStateOf(RomGuide.isBatteryOptimizationIgnored(ctx)) }
    // #17 电量看板卡片的显隐：跟模块设置走，用户在「模块」→「电量看板」里关掉后主页同步退场
    var batteryCardOn by remember { mutableStateOf(batteryCardEnabled(ctx)) }

    // 音乐控制（§5.8）
    var mediaOn by remember { mutableStateOf(ctx.mediaEnabled) }
    var mediaPresetState by remember { mutableStateOf(ctx.mediaPreset) }
    var mP2s by remember { mutableStateOf(ctx.primaryControlsSecondary) }
    var mS2p by remember { mutableStateOf(ctx.secondaryControlsPrimary) }
    var peerMediaState by remember { mutableStateOf(MediaState()) }
    var localMediaState by remember { mutableStateOf(MediaState()) }

    // 音量滑块的可编辑值。对端回推一次就覆盖本地草稿：这样「拖完 → 对端按档位取整 → 回推」
    // 的过程用户能看见，而拖动过程中对端没回推，草稿不会被打断。
    var volDraft by remember { mutableStateOf(0f) }
    LaunchedEffect(peerMediaState.vol) {
        if (peerMediaState.vol >= 0) volDraft = peerMediaState.vol.toFloat()
    }

    val guide = remember { RomGuide.detect(ctx) }

    // 链路由前台服务持有（Activity 销毁也不断），这里只负责拉起来
    LaunchedEffect(Unit) { LinkService.ensureRunning(ctx) }

    DisposableEffect(Unit) {
        LinkHub.uiLog = { line ->
            main.post {
                logs.add(line)
                if (logs.size > 300) logs.removeAt(0)
            }
        }
        onDispose { LinkHub.uiLog = null }
    }

    // 通知使用权只能跳系统设置，回来靠轮询检测
    LaunchedEffect(Unit) {
        while (true) {
            // 链路状态现在由前台服务持有，界面靠轮询同步（不再自己建 session）
            linkState = LinkHub.state
            notifAccess = Prefs.isNotificationAccessGranted(ctx)
            granted = hasBtPermissions(ctx)
            postNotifOk = postNotificationsGranted(ctx)
            listenerOk = LinkHub.listenerConnected
            rtt = LinkHub.lastRttMs
            peerLine = peerLineOf()
            batteryOk = RomGuide.isBatteryOptimizationIgnored(ctx)
            // 卡片开关可能刚在模块详情页被改过，每轮跟着设置同步一次（读的是 Prefs 门面，开销可忽略）
            batteryCardOn = batteryCardEnabled(ctx)
            peerMediaState = LinkHub.peerMedia
            localMediaState = LinkHub.localMedia
            // 音乐控制的方向是两端共享的（对端改了会通过 /media/dir 同步过来），
            // 所以要跟着持久化值走，不能只靠本地点击事件。
            mediaOn = ctx.mediaEnabled
            mediaPresetState = ctx.mediaPreset
            mP2s = ctx.primaryControlsSecondary
            mS2p = ctx.secondaryControlsPrimary
            // 主副角色和同步方向同样是两端共享的（对端改了会通过 /notif/dir 同步过来），
            // 所以要跟着持久化值走，不能只靠本地点击事件刷新界面。
            myRole = ctx.role
            mirror = ctx.mirrorEnabled
            preset = ctx.mirrorPreset
            p2s = ctx.primaryToSecondary
            s2p = ctx.secondaryToPrimary
            dirSource = ctx.directionSource
            mediaDirSource = ctx.mediaDirectionSource
            // 白名单是本机意愿、只在本机改，但改完要退回来才看得到，所以一起轮询刷新
            wlEnabled = ctx.notifWhitelistEnabled
            wlCount = ctx.notifWhitelist.size
            delay(1200)
        }
    }

    LaunchedEffect(granted) {
        if (granted) devices = bondedDevices(adapter)
    }

    val btPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        granted = hasBtPermissions(ctx)
        devices = bondedDevices(adapter)
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    val listState = rememberLazyListState()
    // 日志独立成页后，切回「日志」页也要能自动落到底部
    LaunchedEffect(logs.size) {
        if (logs.isNotEmpty()) listState.animateScrollToItem(logs.size - 1)
    }

    // v1.1-beta8（阶段二第 4 项）：底部菜单栏分页。日志面板原本常驻主页底部，
    // 任意界面截图（含日后商店图/README 配图）都会把对端 deviceId 带出去；
    // 独立成页后，主页回归纯状态展示，日志页只在主动查看时出现。
    var tab by remember { mutableStateOf(0) }
    // P-1：模块页内部的二级导航。null 表示停在列表页，非空表示进了某模块详情。
    // 放在 tab 旁边而不是模块页内部：详情页切到别的 tab 再切回来，应当还停在原来那一步，
    // 免得用户以为是「返回」了却要重新点一遍。
    var openedModuleId by remember { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize()) {
        if (tab == 2) {
            val openId = openedModuleId
            if (openId != null) {
                ModuleDetailScreen(
                    moduleId = openId,
                    onBack = { openedModuleId = null },
                    // 与日志页同理：不带走 weight，内层 fillMaxSize 会把底栏挤出屏幕
                    modifier = Modifier.weight(1f)
                )
            } else {
                ModuleListScreen(
                    onOpenModule = { openedModuleId = it },
                    modifier = Modifier.weight(1f)
                )
            }
        } else if (tab == 1) {
            LogPane(
                logs = logs,
                listState = listState,
                onRepair = { LinkHub.repairListener(ctx) },
                onClear = {
                    logs.clear()
                    LinkHub.clearLog()
                },
                // 必须带走 weight：否则内层 fillMaxSize 会吃掉整个屏幕高度，底栏被挤出屏幕
                modifier = Modifier.weight(1f)
            )
        } else {
            Column(
                modifier = Modifier
                    .weight(1f)
                    // 卡片越加越多，必须可滚动 —— 否则新增的「音乐控制」会被挤出屏幕且够不着。
                    // 注意：滚动容器里不能再用 weight()，所以日志区没有留在本页，而是独立成页。
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp)
                    .padding(top = 38.dp, bottom = 12.dp)
            ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("DualLink · M0", style = MaterialTheme.typography.titleLarge)
            // 顶部状态胶囊（方案 §6.3「App 名 + 连接状态胶囊」）：energy 只点亮这一处
            LinkStatusPill(state = linkState, label = stateText(linkState))
        }
        Text(
            "状态：${stateText(linkState)} ｜ 本机：${btName(adapter)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            "监听器${if (listenerOk) "在线" else "掉线"} ｜ 心跳${if (rtt >= 0) " ${rtt}ms" else " —"}" +
                if (peerLine.isEmpty()) "" else " ｜ $peerLine",
            style = MaterialTheme.typography.labelSmall,
            color = if (listenerOk) MaterialTheme.colorScheme.onSurfaceVariant
            else MaterialTheme.colorScheme.error
        )
        // 阶段三 #9：真活判据独立成行。上面那行说的是「链路侧有没有收到监听器回调」，
        // 这行说的是「监听器此刻到底有没有在收系统通知」——两回事，不能合成一句。
        if (notifAccess) {
            Text(
                freshnessText,
                style = MaterialTheme.typography.labelSmall,
                color = when (freshness) {
                    NotifGuard.Freshness.DEAD,
                    NotifGuard.Freshness.NO_INSTANCE,
                    NotifGuard.Freshness.NO_ACCESS ->
                        MaterialTheme.colorScheme.error
                    NotifGuard.Freshness.STALE -> MaterialTheme.colorScheme.tertiary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }

        // ---------------- 电量看板（#17） ----------------
        // 模块被停用、或卡片开关关掉时整块退场：不在主页留一张空壳卡片
        if (batteryCardOn && ModuleRegistry.isEnabled(ctx, BatteryModule.id)) {
            Spacer(Modifier.height(8.dp))
            BatteryBoardCard()
        }

        // ---------------- 权限 ----------------
        // 三项权限都满足后整卡退场：条件已满足，提示就不该继续占位
        AnimatedVisibility(
            visible = !granted || !notifAccess || !postNotifOk,
            enter = fadeIn(animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()) +
                expandVertically(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()),
            exit = fadeOut(animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()) +
                shrinkVertically(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()),
            label = "permission-card",
        ) {
            Spacer(Modifier.height(8.dp))
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("还需要授权", style = MaterialTheme.typography.labelLarge)
                    if (!granted) {
                        Button(
                            onClick = { btPermLauncher.launch(requiredBtPermissions()) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("授予蓝牙权限")
                        }
                    }
                    if (!notifAccess) {
                        Button(
                            onClick = {
                                runCatching {
                                    ctx.startActivity(
                                        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                    )
                                }.onFailure {
                                    LinkHub.log("无法打开通知使用权页面：${it.message}")
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Filled.Notifications, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("开启通知使用权（读通知必需）")
                        }
                    }
                    if (!postNotifOk) {
                        Button(
                            onClick = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                    notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Filled.Notifications, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("允许发送通知（镜像必需）")
                        }
                    }
                    // 权限被永久拒绝（或当初点了「稍后设置」）时的回头路：重新进「开始界面」，
                    // 按本机 ROM 给出精确路径与深链
                    OutlinedButton(
                        onClick = onOpenPermissionGuide,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("打开权限引导")
                    }
                }
            }
        }

        // ---------------- 连接 ----------------
        Spacer(Modifier.height(8.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("连接", style = MaterialTheme.typography.labelLarge)
                    LinkStatusPill(state = linkState, label = stateText(linkState))
                }

                LazyColumn(Modifier.heightIn(max = 112.dp)) {
                    items(devices) { dev ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = selected?.address == dev.address,
                                    onClick = { selected = dev }
                                )
                                .padding(vertical = 1.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selected?.address == dev.address,
                                onClick = { selected = dev }
                            )
                            Text(dev.safeName(), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }

                ConnectionActionRow(
                    canListen = granted && linkState != LinkState.CONNECTED,
                    // 「连接」只要权限够、又没连上就可以点：之前要求 selected != null，
                    // 解绑后没有任何选中项时按钮是灰的，用户看不出为什么点不动。
                    // 现在改成可点 + 点了给明确提示。
                    canConnect = granted && linkState != LinkState.CONNECTED,
                    onListen = { LinkService.listen(ctx) },
                    onConnect = {
                        val target = selected
                        if (target == null) {
                            LinkHub.log(
                                if (devices.isEmpty()) "没有已配对设备，请先在系统蓝牙里配对，再点「刷新」"
                                else "请先在上方列表里选择要连接的对端设备"
                            )
                        } else {
                            LinkService.connect(ctx, target)
                        }
                    },
                    onDisconnect = { LinkService.disconnect(ctx) }
                )

                // 操作提示从主页最底部上移到「连接」卡内，紧贴按钮更易看到
                Text(
                    "A 机点「监听」→ B 机选中 A 点「连接」→ 触发一条微信通知看对端",
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }

        // ---------------- 保活（方案 §7.1 三路）----------------
        Spacer(Modifier.height(8.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("保活", style = MaterialTheme.typography.labelLarge)
                    Text(
                        "前台服务运行中",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                // 真正起作用的两路，直接摊开给用户看，而不是藏在下面两张卡里
                Text(
                    "① 前台服务（connectedDevice）— 进程优先级已提升\n" +
                        "② 电池优化 — " + if (batteryOk) "已豁免" else "未豁免（去下面的省电设置里点一下）",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "③ 自启动 / 省电策略 — 需手动设置，见下方「省电设置」",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    // 注意括号：`"a" + if (c) "x" else "y" + "z"` 会把 "z" 只接到 else 分支上
                    // R5：上次对端是完整蓝牙 MAC，属硬件身份，这里只留 OUI 段
                    "自动重连：" + (if (ctx.autoConnect) "开" else "关") +
                        "｜上次对端 " + ctx.lastPeerMac.let {
                            if (it.isEmpty()) "—" else LinkHub.maskedMac(it)
                        },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // ---------------- 省电引导（方案 §7.2 第④层）----------------
        Spacer(Modifier.height(8.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("省电设置（${guide.rom.label}）", style = MaterialTheme.typography.labelLarge)
                    Text(
                        if (batteryOk) "已豁免" else "未豁免",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (batteryOk) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.error
                    )
                }
                Text(
                    "系统会冻结后台 App。不做这几步，熄屏久了收不到通知。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                guide.steps.forEachIndexed { i, step ->
                    Text(
                        "${i + 1}. $step",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Button(
                        onClick = {
                            RomGuide.openBestSettings(ctx, guide)?.let { LinkHub.log(it) }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("去开启后台权限") }

                    FilledTonalButton(
                        onClick = {
                            runCatching {
                                ctx.startActivity(RomGuide.requestIgnoreBatteryOptimization(ctx))
                            }.onFailure {
                                LinkHub.log("无法申请忽略电池优化：${it.message}")
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("忽略电池优化") }
                }
            }
        }

        // ---------------- 兼容性自检（分发测试用）----------------
        Spacer(Modifier.height(8.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("兼容性自检（${guide.rom.short}）", style = MaterialTheme.typography.labelLarge)
                    Text(CompatReport.modelLine(), style = MaterialTheme.typography.labelSmall)
                }
                Text(
                    "识别依据：" + guide.evidence,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "App " + CompatReport.appVersion(ctx),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "分发测试时让对方点「复制报告」，把整段文本发回即可定位问题。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            val report = CompatReport.build(ctx)
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            if (cm == null) {
                                LinkHub.log("剪贴板不可用，无法复制报告")
                            } else {
                                cm.setPrimaryClip(
                                    ClipData.newPlainText("DualLink 兼容性报告", report)
                                )
                                LinkHub.log("兼容性报告已复制（${report.length} 字），直接粘贴发给开发者")
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_content_copy),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("复制报告")
                    }

                    OutlinedButton(
                        onClick = {
                            RomGuide.openBestSettings(ctx, guide)?.let { LinkHub.log(it) }
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("打开后台设置") }
                }
            }
        }

        // ---------------- 本机角色（独立卡片，仅调整展示位置，逻辑不变）----------------
        Spacer(Modifier.height(8.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("本机角色", style = MaterialTheme.typography.labelLarge)
                Text(
                    "切换会同步对端设备",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                SegmentedChoiceRow(
                    options = Role.entries,
                    selected = myRole,
                    label = { it.label },
                    onSelect = { r ->
                        if (myRole != r) {
                            val oldP2s = p2s
                            val oldS2p = s2p
                            myRole = r
                            ctx.role = r
                            // 主副对调后，「主力→备用」指向的是另一台机器了。为了保持实际的
                            // 通知流向不变，这里把两个单方向开关翻转一次，再连带角色一起推给对端。
                            p2s = oldS2p
                            s2p = oldP2s
                            ctx.primaryToSecondary = p2s
                            ctx.secondaryToPrimary = s2p
                            ctx.directionOverridden = true
                            preset = switchesToPreset(p2s, s2p)
                            ctx.mirrorPreset = preset
                            LinkHub.pushDirectionConfig(ctx)
                        }
                    }
                )
            }
        }

        // ---------------- 通知镜像（方案 §5.6.4 三层）----------------
        Spacer(Modifier.height(8.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("通知镜像", style = MaterialTheme.typography.labelLarge)
                        Text(
                            "① 总开关",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = mirror,
                        onCheckedChange = {
                            mirror = it
                            ctx.mirrorEnabled = it
                            LinkHub.pushDirectionConfig(ctx)
                        }
                    )
                }

                // v1.1-beta7：通知监听「假在线」状态行 —— 只在权限已授予、但监听器实例仍为 null 时出现。
                // v1.1-beta8：并入 NotifGuard 的后台自愈计数，把「自动重试了几次、还在被拦」讲明白。
                // 阶段三 #9：空壳实例（listenerConnected 仍为 true 但连接探针失败）也落进这条告警，
                // 否则页面显示「在线」而实际一条通知都收不到。
                if (notifAccess && (!listenerAlive ||
                        freshness == NotifGuard.Freshness.DEAD ||
                        freshness == NotifGuard.Freshness.NO_INSTANCE)
                ) {
                    Text(
                        "通知监听未生效，消息无法镜像",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            when {
                                rebindMsg.isNotBlank() -> rebindMsg
                                guardFailures > 0 ->
                                    "后台已自动重试 $guardAttempts 次仍未生效，系统仍在拦截绑定"
                                else -> "授权已给，但系统没有真正绑定监听器（后台每 60s 自动重试）"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f).padding(end = 8.dp)
                        )
                        OutlinedButton(onClick = {
                            rebindMsg = "已请求重绑，等待系统响应…"
                            rebindSeq += 1
                            NotifListenerService.requestRebind(ctx, "manual")
                        }) { Text("重新绑定", fontSize = 12.sp) }
                    }
                    // 连续失败 3 次以上：自动重试已经属于碰运气，说明这台 ROM 的策略窗口
                    // 对后台 bind 是硬拦，给一条确定的系统侧出路，别让用户死等。
                    if (guardFailures >= 3) {
                        OutlinedButton(
                            onClick = { RomGuide.openBestSettings(ctx, guide) },
                            modifier = Modifier.padding(top = 6.dp)
                        ) { Text("去放行自启动 / 后台运行", fontSize = 12.sp) }
                    }
                }

                Text(
                    "② 同步方向",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                SegmentedChoiceRow(
                    options = listOf(
                        MirrorPreset.PRIMARY_TO_SECONDARY,
                        MirrorPreset.SECONDARY_TO_PRIMARY,
                        MirrorPreset.BOTH,
                    ),
                    selected = preset,
                    label = { it.label },
                    onSelect = { p ->
                        preset = p
                        ctx.mirrorPreset = p
                        ctx.directionOverridden = true
                        p2s = ctx.primaryToSecondary
                        s2p = ctx.secondaryToPrimary
                        LinkHub.pushDirectionConfig(ctx)
                    }
                )

                // K-03：对端同步下来的方向必须显式标注来源，不能让用户以为是自己设的。
                if (dirSource == DIRECTION_SOURCE_PEER) {
                    Text(
                        "当前方向由对端设备同步而来；在本机改动会覆盖对端的设置",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // 选到「双向」才展开单方向开关：展开=出现更多控制，收起=配置已简化
                AnimatedVisibility(
                    visible = preset == MirrorPreset.BOTH,
                    enter = fadeIn(animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()) +
                        expandVertically(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()),
                    exit = fadeOut(animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()) +
                        shrinkVertically(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()),
                    label = "mirror-both-switches",
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            "③ 单方向开关",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        SwitchRow("主力机 → 备用机", p2s) {
                            p2s = it
                            ctx.primaryToSecondary = it
                            ctx.directionOverridden = true
                            preset = switchesToPreset(p2s, s2p)
                            ctx.mirrorPreset = preset
                            LinkHub.pushDirectionConfig(ctx)
                        }
                        SwitchRow("备用机 → 主力机", s2p) {
                            s2p = it
                            ctx.secondaryToPrimary = it
                            ctx.directionOverridden = true
                            preset = switchesToPreset(p2s, s2p)
                            ctx.mirrorPreset = preset
                            LinkHub.pushDirectionConfig(ctx)
                        }
                    }
                }

                // 震动反馈开关：只控制本机收通知时震不震，不影响对端发送
                SwitchRow("收到镜像通知时震动", haptic) {
                    haptic = it
                    ctx.notifHaptic = it
                }
                Text(
                    "可能要应用管理同步关闭才生效",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text(
                    if (mirror) "当前：${activeDirection(myRole, p2s, s2p)}" else "已关闭，通知不再同步",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        // ---------------- 对端绑定（K-01 应用层准入）----------------
        // 握手时只有信任列表里的 deviceId 才被放行。换对端手机 / 对端恢复出厂后，
        // 本机必须先点一次「解除绑定」，否则旧记录会让新设备一直被拒。
        Spacer(Modifier.height(8.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("对端绑定", style = MaterialTheme.typography.labelLarge)
                        Text(
                            bindingSummary(trustedIds, trustedNames),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(onClick = {
                        LinkHub.resetPeerBinding(ctx)
                        trustedIds = emptySet()
                        trustedNames = emptyMap()
                    }) { Text("解除绑定") }
                }
                Text(
                    "换备用机、对端恢复出厂或换机后：本机点「解除绑定」，两端重新配对再连接",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // ---------------- 消息同步应用白名单（v1.1-beta5）----------------
        // 只决定「哪些应用的通知发给对端」，本机通知栏照旧；开关关闭时行为等同 beta4。
        Spacer(Modifier.height(8.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("消息同步应用", style = MaterialTheme.typography.labelLarge)
                        Text(
                            "选择哪些应用的通知才镜像到另一台手机",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        if (wlEnabled) "仅同步所选 $wlCount 个" else "全部同步",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                FilledTonalButton(onClick = onOpenWhitelist, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.AutoMirrored.Filled.List, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("选择要同步的应用")
                }
            }
        }

        // ---------------- 音乐播放控制（方案 §5.8）----------------
        // 和上面的通知镜像**完全独立**：另一套开关、另一套方向、另一套持久化键。
        Spacer(Modifier.height(8.dp))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("音乐控制", style = MaterialTheme.typography.labelLarge)
                        Text(
                            "① 总开关（与通知镜像互相独立）",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = mediaOn,
                        onCheckedChange = {
                            mediaOn = it
                            ctx.mediaEnabled = it
                            LinkHub.pushMediaDirectionConfig(ctx)
                        }
                    )
                }

                Text(
                    // 未连接时不报具体播放状态，避免把上次缓存的旧状态当成现状。
                    if (linkState == LinkState.CONNECTED) mediaStatusLabel(peerMediaState) else "对端播放控制",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    if (linkState == LinkState.CONNECTED) mediaLine(peerMediaState) else "未连接",
                    style = MaterialTheme.typography.bodySmall
                )

                MediaTransportRow(
                    playing = peerMediaState.playing,
                    enabled = linkState == LinkState.CONNECTED &&
                        mayControlPeer(myRole, mediaOn, mP2s, mS2p),
                    onPrev = { LinkHub.sendMediaCmd(ctx, MediaAction.PREV) },
                    onToggle = { LinkHub.sendMediaCmd(ctx, MediaAction.TOGGLE) },
                    onNext = { LinkHub.sendMediaCmd(ctx, MediaAction.NEXT) }
                )

                // 音量：调的是**对端手机的媒体音量**（系统音频流），不是播放器内部的音量条。
                // 只在拖动结束时发命令 —— 拖动中每帧都发会把链路打满，而系统音量档位本来就很粗，
                // 中间态没有意义。没有活动播放会话也能调（先把对端音量摆好再放歌是常见操作）。
                Text(
                    if (peerMediaState.vol < 0) "对端音量（对端尚未上报）"
                    else "对端音量 ${peerMediaState.vol}%",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val canSetVolume = linkState == LinkState.CONNECTED &&
                        mayControlPeer(myRole, mediaOn, mP2s, mS2p)
                    Icon(
                        painter = painterResource(R.drawable.ic_volume_down),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Slider(
                        value = volDraft,
                        onValueChange = { volDraft = it },
                        onValueChangeFinished = {
                            LinkHub.sendMediaCmd(ctx, MediaAction.SET_VOLUME, volDraft.toInt())
                        },
                        valueRange = 0f..100f,
                        modifier = Modifier.weight(1f),
                        enabled = canSetVolume
                    )
                    Text("${volDraft.toInt()}%", fontSize = 10.sp)
                }

                Text(
                    "② 控制方向",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                SegmentedChoiceRow(
                    options = listOf(
                        MediaPreset.PRIMARY_CONTROLS_SECONDARY,
                        MediaPreset.SECONDARY_CONTROLS_PRIMARY,
                        MediaPreset.BOTH,
                    ),
                    selected = mediaPresetState,
                    label = { it.label },
                    onSelect = { p ->
                        mediaPresetState = p
                        ctx.mediaPreset = p
                        ctx.mediaDirectionOverridden = true
                        mP2s = ctx.primaryControlsSecondary
                        mS2p = ctx.secondaryControlsPrimary
                        LinkHub.pushMediaDirectionConfig(ctx)
                    }
                )

                // K-04：同通知镜像，对端同步下来的控制方向要标出来。
                if (mediaDirSource == DIRECTION_SOURCE_PEER) {
                    Text(
                        "当前控制方向由对端设备同步而来；在本机改动会覆盖对端的设置",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                AnimatedVisibility(
                    visible = mediaPresetState == MediaPreset.BOTH,
                    enter = fadeIn(animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()) +
                        expandVertically(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()),
                    exit = fadeOut(animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()) +
                        shrinkVertically(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()),
                    label = "media-both-switches",
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            "③ 单方向开关",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        SwitchRow("主力机可控制备用机", mP2s) {
                            mP2s = it
                            ctx.primaryControlsSecondary = it
                            ctx.mediaDirectionOverridden = true
                            mediaPresetState = mediaSwitchesToPreset(mP2s, mS2p)
                            ctx.mediaPreset = mediaPresetState
                            LinkHub.pushMediaDirectionConfig(ctx)
                        }
                        SwitchRow("备用机可控制主力机", mS2p) {
                            mS2p = it
                            ctx.secondaryControlsPrimary = it
                            ctx.mediaDirectionOverridden = true
                            mediaPresetState = mediaSwitchesToPreset(mP2s, mS2p)
                            ctx.mediaPreset = mediaPresetState
                            LinkHub.pushMediaDirectionConfig(ctx)
                        }
                    }
                }

                Text(
                    when {
                        !mediaOn -> "已关闭：两端都不能互相控制播放"
                        mayControlPeer(myRole, mediaOn, mP2s, mS2p) -> "本机可以控制对端播放"
                        else -> "只有对端可以控制本机播放"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                // 总开关是「本机意愿」，故意不跟对端同步 —— 但不一致时命令会被静默拒收，
                // 必须在界面上说清楚，否则用户只会觉得「点了没反应」。
                if (linkState == LinkState.CONNECTED && LinkHub.peerMediaEnabled != mediaOn) {
                    Text(
                        "⚠️ 对端音乐控制开关是「${if (LinkHub.peerMediaEnabled) "开" else "关"}」" +
                            "，与本机不一致时指令会被拒收",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                Text(
                    "本机：" + mediaLine(localMediaState),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        // 主页最底部：两句产品文案（操作提示已上移到「连接」卡内）
        HorizontalDivider(Modifier.padding(top = 6.dp))
        Text(
            "云飞：「其实人是可以带两台手机的」",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Normal,
            modifier = Modifier.padding(top = 4.dp).fillMaxWidth(),
            textAlign = TextAlign.Center
        )
        Text(
            "你的第二部手机，何必是苹果",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Normal,
            modifier = Modifier.padding(top = 2.dp).fillMaxWidth(),
            textAlign = TextAlign.Center
        )
            }   // 主页滚动内容结束
        }

        // 底部菜单栏：主页 / 日志（v1.1-beta8 阶段二第 4 项）/ 模块（P-1）
        NavigationBar {
            NavigationBarItem(
                selected = tab == 0,
                onClick = { tab = 0 },
                icon = { Icon(Icons.Filled.Home, contentDescription = null) },
                label = { Text("主页") }
            )
            NavigationBarItem(
                selected = tab == 1,
                onClick = { tab = 1 },
                icon = { Icon(Icons.AutoMirrored.Filled.List, contentDescription = null) },
                label = { Text("日志") }
            )
            // P-1：模块页。放在「日志」右侧而不是插在主页与日志之间，
            // 是为了不让「主页 / 日志」这两个高频入口的位置发生位移。
            NavigationBarItem(
                selected = tab == 2,
                onClick = { tab = 2 },
                icon = { Icon(Icons.Filled.Build, contentDescription = null) },
                label = { Text("模块") }
            )
        }
    }
}

/**
 * 日志页（v1.1-beta8）：把原本常驻主页底部的日志面板独立成一整页。
 * 主页负责权限、连接与开关，这一页只负责看日志、修复监听、清空。
 */
@Composable
private fun LogPane(
    logs: List<String>,
    listState: LazyListState,
    onRepair: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp)
            .padding(top = 38.dp, bottom = 8.dp)
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("运行日志", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilledTonalButton(onClick = onRepair) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("修复监听")
                }
                OutlinedButton(onClick = onClear) {
                    Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("清空")
                }
            }
        }
        Text(
            "共 ${logs.size} 条 ｜ 只记包名与状态，不含通知标题正文",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            "截屏注意隐私：本页含对端设备标识，外发前请先遮挡",
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp))
                .padding(8.dp)
        ) {
            if (logs.isEmpty()) {
                Text(
                    "暂无日志",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    items(logs) { line ->
                        Text(
                            line,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

private fun stateText(s: LinkState): String = when (s) {
    LinkState.IDLE -> "未连接"
    LinkState.LISTENING -> "等待连接"
    LinkState.CONNECTING -> "连接中"
    LinkState.CONNECTED -> "已连接"
    LinkState.RECONNECTING -> "重连中"
    LinkState.ERROR -> "出错"
}

/**
 * 「对端绑定」卡片的状态行。
 *
 * 只写「已绑定 N 台」时，换过备用机的人分不清绑的是新机还是旧记录——而旧记录正是
 * 握手被拒的原因（要手点「解除绑定」）。所以优先写设备名；名字没记下来
 * （升级前就绑好的、旧版本没有该字段）退回短 deviceId，不能让这行空着。
 */
private fun bindingSummary(ids: Set<String>, names: Map<String, String>): String {
    if (ids.isEmpty()) return "尚未绑定，下一台连接的设备会被自动信任"
    val label = ids.sorted().joinToString("、") { id ->
        names[id]?.takeIf { it.isNotEmpty() } ?: LinkHub.maskedId(id)
    }
    return "已绑定 ${ids.size} 台：$label，其他设备握手时会被拒绝"
}

private fun peerLineOf(): String {
    if (LinkHub.peerRole.isEmpty()) return "未握手"
    // R5：主页是商店图与随手截图的取景地，对端标识只露前 6 位
    return "对端 ${LinkHub.maskedId(LinkHub.peerDeviceId)}（${LinkHub.peerRole}）" +
        " p2s=${LinkHub.peerP2s} s2p=${LinkHub.peerS2p}"
}

private fun activeDirection(role: Role, p2s: Boolean, s2p: Boolean): String = when {
    p2s && s2p -> "双向同步"
    role == Role.PRIMARY && p2s -> "本机(主力) → 备用机"
    role == Role.SECONDARY && s2p -> "本机(备用) → 主力机"
    role == Role.PRIMARY && s2p -> "备用机 → 本机(主力)"
    role == Role.SECONDARY && p2s -> "主力机 → 本机(备用)"
    else -> "无（两个方向都关了）"
}

/**
 * 一行描述「在放什么」。
 *
 * 三种情况要分清楚，否则 UI 会出现空白行让人以为坏了：
 * - 没有播放会话 → 「没有正在播放的音乐」
 * - 有会话但播放器不上报标题 → 用应用名兜底
 * - 正常 → 「▶ 歌名 — 歌手」
 */
private fun mediaLine(s: MediaState): String = when {
    !s.hasSession -> "没有正在播放的音乐"
    s.title.isEmpty() -> (if (s.playing) "▶ " else "⏸ ") + s.app.ifEmpty { "未知应用" }
    else -> (if (s.playing) "▶ " else "⏸ ") + s.title +
        (if (s.artist.isNotEmpty()) " — ${s.artist}" else "")
}

/**
 * 媒体卡片的小标题：**必须跟着对端真实状态走**。
 *
 * v1.1-beta7 之前这里写死「对端正在播放」，对端暂停、甚至根本没有播放会话时仍显示"正在播放"，
 * 与下一行由 [mediaLine] 给出的 ▶ / ⏸ / 无会话文案自相矛盾。
 * 现在按 hasSession / playing 分三态，语义与 [mediaLine] 一一对应。
 */
private fun mediaStatusLabel(s: MediaState): String = when {
    !s.hasSession -> "对端没有播放会话"
    s.playing -> "对端正在播放"
    else -> "对端已暂停"
}

@Suppress("MissingPermission")
private fun bondedDevices(adapter: android.bluetooth.BluetoothAdapter?): List<BluetoothDevice> {
    val a = adapter ?: return emptyList()
    return try {
        a.bondedDevices?.sortedBy { it.safeName() } ?: emptyList()
    } catch (e: SecurityException) {
        emptyList()
    }
}

/** API 33+ 才有 POST_NOTIFICATIONS 运行时权限；低版本默认有。 */
private fun postNotificationsGranted(ctx: android.content.Context): Boolean =
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) true
    else ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED

/** 没授权时 adapter.name 会抛 SecurityException —— 必须兜住，否则一启动就崩。 */
@Suppress("MissingPermission")
private fun btName(a: android.bluetooth.BluetoothAdapter?): String = try {
    a?.name ?: "无蓝牙"
} catch (e: SecurityException) {
    "蓝牙（未授权）"
}

/**
 * 电量看板卡片开关（#17）。
 *
 * 用模块声明的设置项读，而不是自己写一个 Preference 键：模块被卸载/重装时
 * 默认值只在一处维护，主页与模块详情页永远同一个口径。
 */
private fun batteryCardEnabled(ctx: android.content.Context): Boolean {
    val setting = BatteryModule.settings.firstOrNull { it.key == BatteryModule.SETTING_HOME_CARD }
        ?: return true
    return ModuleSettings.readBool(ctx, BatteryModule.id, setting)
}

@Preview(name = "开关行 · 浅色", showBackground = true)
@Preview(name = "开关行 · 深色", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SwitchRowPreview() {
    DualLinkTheme(dynamicColor = false) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SwitchRow("主力机 → 备用机", true) {}
            SwitchRow("收到镜像通知时震动", false) {}
        }
    }
}
