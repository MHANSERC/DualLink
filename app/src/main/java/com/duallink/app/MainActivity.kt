package com.duallink.app

import android.Manifest
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.ClipData
import android.content.ClipboardManager
import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import com.duallink.app.audio.AudioHandover
import com.duallink.app.diag.CompatReport
import com.duallink.app.launcher.LauncherIcon
import com.duallink.app.link.LinkHub
import com.duallink.app.link.LinkService
import com.duallink.app.link.LinkState
import com.duallink.app.media.MediaWake
import com.duallink.app.media.WakeAlert
import com.duallink.app.m0.hasBtPermissions
import com.duallink.app.m0.requiredBtPermissions
import com.duallink.app.m0.safeName
import com.duallink.app.model.MEDIA_WAKE_MAX_APPS
import com.duallink.app.model.MediaControlBlock
import com.duallink.app.model.MediaPreset
import com.duallink.app.model.MirrorPreset
import com.duallink.app.model.Role
import com.duallink.app.model.mediaControlBlock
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
import com.duallink.app.prefs.Prefs.mediaWakeApps
import com.duallink.app.prefs.Prefs.mediaWakeConsentOk
import com.duallink.app.prefs.Prefs.mirrorEnabled
import com.duallink.app.prefs.Prefs.mirrorPreset
import com.duallink.app.prefs.Prefs.notifAvatarBadge
import com.duallink.app.prefs.Prefs.notifHaptic
import com.duallink.app.prefs.Prefs.trustedPeerIds
import com.duallink.app.prefs.Prefs.peerNames
import com.duallink.app.prefs.Prefs.notifWhitelist
import com.duallink.app.prefs.Prefs.notifWhitelistEnabled
import com.duallink.app.prefs.Prefs.launcherIconLight
import com.duallink.app.prefs.Prefs.hideFromRecents
import com.duallink.app.prefs.Prefs.primaryControlsSecondary
import com.duallink.app.prefs.Prefs.primaryToSecondary
import com.duallink.app.prefs.Prefs.role
import com.duallink.app.rom.OverlayAccess
import com.duallink.app.rom.RomGuide
import com.duallink.app.prefs.Prefs.autoConnect
import com.duallink.app.prefs.Prefs.lastPeerMac
import com.duallink.app.prefs.Prefs.secondaryControlsPrimary
import com.duallink.app.prefs.Prefs.secondaryToPrimary
import com.duallink.app.notif.NotifGuard
import com.duallink.app.notif.NotifListenerService
import com.duallink.app.prefs.Prefs.startPermissionDone
import com.duallink.app.module.GuardConfirm
import com.duallink.app.module.ModuleRegistry
import com.duallink.app.module.ModuleSettings
import com.duallink.app.module.builtin.BatteryModule
import com.duallink.app.module.builtin.FindModule
import com.duallink.app.ui.BatteryBoardCard
import com.duallink.app.ui.HomeAudioHandoverBlock
import com.duallink.app.ui.HomeCard
import com.duallink.app.ui.HomeLayout
import com.duallink.app.ui.HomeOrderEditorCard
import com.duallink.app.ui.ModuleDetailScreen
import com.duallink.app.ui.ModuleListScreen
import com.duallink.app.ui.NotifHistoryCard
import com.duallink.app.ui.NotifHistoryScreen
import com.duallink.app.ui.NotifWhitelistScreen
import com.duallink.app.ui.AppEntry
import com.duallink.app.ui.loadLaunchableApps
import com.duallink.app.ui.components.ConnectionActionRow
import com.duallink.app.ui.components.LinkStatusPill
import com.duallink.app.ui.components.MediaTransportRow
import com.duallink.app.ui.components.SectionCard
import com.duallink.app.ui.components.SegmentedChoiceRow
import com.duallink.app.ui.components.StatusTag
import com.duallink.app.ui.components.TagTone
import com.duallink.app.ui.OnboardingScreen
import com.duallink.app.ui.RecentsHide
import com.duallink.app.ui.theme.ArtState
import com.duallink.app.ui.theme.DualLinkTheme
import com.duallink.app.ui.theme.EnergyMark
import com.duallink.app.ui.theme.LocalArt
import com.duallink.app.ui.theme.LocalEnergy
import com.duallink.app.ui.theme.Spacing
import com.duallink.app.ui.theme.energyAmbient
import com.duallink.proto.MediaAction
import com.duallink.proto.MediaState
import com.duallink.proto.MediaWakeApp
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
     * v1.1 加固 A4：这里再加一层 debuggable 早退，release 包连 startService 都不转发，
     * 与服务侧判定形成双保险（Activity 本身是 LAUNCHER 入口，谁都能 start，必须自己挡）。
     *
     * 用法：adb shell am start -a debug_inject --es kind valid -n com.duallink.app/.MainActivity
     */
    private fun handleDebugInject(intent: Intent?) {
        if (intent?.action != LinkService.ACTION_DEBUG_INJECT) return
        if ((applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) == 0) return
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
        // 桌面图标底色：把系统里的 alias 状态与本地偏好对齐（恢复备份 / 覆盖安装后也能自愈）
        LauncherIcon.syncFromPrefs(this)
        // 后台隐藏：任务属性不跨进程保留，每次冷启动按持久化偏好重新落一次
        if (this.hideFromRecents && !RecentsHide.setHidden(this, true)) {
            LinkHub.log("⚠️ 后台隐藏恢复失败（系统未接受任务属性）")
        }
        // 美术模块的开关在盘上（模块注册表 + Prefs），这里读一次变成可观察状态，
        // 之后用户在模块页拨开关会经 ArtModule 回调实时推过来。必须排在 LinkHub.init 之后：
        // 注册表里的内置模块是那时才登记的。
        ArtState.load(this)
        handleDebugInject(intent)
        setContent {
            DualLinkTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val appCtx = LocalContext.current
                    // 敏感操作对端确认（关闭找手机 / 关闭或修改防丢报警）：应用在前台时直接弹窗，
                    // 用户必须点「允许 / 拒绝」；后台/锁屏时由 GuardConfirm 的高优先级通知承载同一确认。
                    val guardReq by GuardConfirm.incomingUi.collectAsState()
                    val currentGuard = guardReq
                    if (currentGuard != null) {
                        AlertDialog(
                            onDismissRequest = { /* 必须明确允许或拒绝，点外部/返回不关闭；超时自动撤 */ },
                            title = { Text("对端请求确认") },
                            text = {
                                Text(
                                    "对端请求${currentGuard.summary}，是否允许？\n" +
                                        "允许后对端才会生效；拒绝则对端保持原样。"
                                )
                            },
                            confirmButton = {
                                Button(onClick = { GuardConfirm.respond(appCtx, currentGuard.id, approve = true) }) {
                                    Text("允许")
                                }
                            },
                            dismissButton = {
                                OutlinedButton(onClick = { GuardConfirm.respond(appCtx, currentGuard.id, approve = false) }) {
                                    Text("拒绝")
                                }
                            },
                        )
                    }
                    // 蓝牙耳机流转（2026-12-27）：对端请求把耳机切到本机时，前台直接弹确认；
                    // 后台 / 锁屏由 AudioHandover 的高优先级通知承载同一确认（应用在前台优先用弹窗）。
                    val audioReq by AudioHandover.incoming.collectAsState()
                    val currentAudio = audioReq
                    if (currentAudio != null) {
                        AlertDialog(
                            onDismissRequest = { /* 必须明确允许或拒绝，点外部/返回不关闭；超时自动拒绝 */ },
                            title = { Text(if (currentAudio.pull) "对端请求拉取蓝牙耳机" else "对端请求接管蓝牙耳机") },
                            text = {
                                Text(
                                    if (currentAudio.pull) {
                                        "对端请求把本机蓝牙耳机「${currentAudio.name}」（${currentAudio.maskedMac}）拉到对端，是否允许？\n" +
                                            "允许后本机会断开该耳机，对端尝试连接；拒绝则本机耳机保持原样。"
                                    } else {
                                        "对端请求把耳机「${currentAudio.name}」（${currentAudio.maskedMac}）切到本机，是否允许？\n" +
                                            "允许后对端会断开该耳机，本机尝试连接；拒绝则对端保持原样。"
                                    }
                                )
                            },
                            confirmButton = {
                                Button(onClick = { AudioHandover.respond(appCtx, currentAudio.id, allow = true) }) {
                                    Text("允许")
                                }
                            },
                            dismissButton = {
                                OutlinedButton(onClick = { AudioHandover.respond(appCtx, currentAudio.id, allow = false) }) {
                                    Text("拒绝")
                                }
                            },
                        )
                    }
                    // 首启分支（#27 首次引导合一）：没走过引导就先走「角色 → 蓝牙权限 → 配对与连接
                    // → 通知使用权 → 电池与后台」五步向导，免得进了主页才发现扫描不到对端、收不到通知。
                    // 注意 MirrorScreen 内部行为（含 LinkService.ensureRunning）一点没动，这里只做入口切换。
                    var startDone by remember { mutableStateOf(appCtx.startPermissionDone) }
                    // 二级页（消息同步应用 / 权限引导）不再换掉主页：主页留在下面，二级页盖在上面，
                    // 做「容器变换」——从被点的那张卡片带圆角长到整屏，退回时原路缩回那张卡片。
                    // closing 表示正在往回缩：缩完才把 open 置 false，页面这时才从组合里摘掉，
                    // 摘早了就成了硬切，容器没有地方缩回去。
                    var whitelistOpen by remember { mutableStateOf(false) }
                    var whitelistClosing by remember { mutableStateOf(false) }
                    var whitelistOrigin by remember { mutableStateOf<Rect?>(null) }
                    var guideOpen by remember { mutableStateOf(false) }
                    var guideClosing by remember { mutableStateOf(false) }
                    var guideOrigin by remember { mutableStateOf<Rect?>(null) }
                    // 历史消息二级页：主页「历史消息」卡片点开后盖在主页上，同样从卡片长到整屏、缩回卡片
                    var historyOpen by remember { mutableStateOf(false) }
                    var historyClosing by remember { mutableStateOf(false) }
                    var historyOrigin by remember { mutableStateOf<Rect?>(null) }
                    // 系统返回手势：二级页里先把二级页收起来，而不是直接退出应用
                    BackHandler(enabled = whitelistOpen && !whitelistClosing) { whitelistClosing = true }
                    BackHandler(enabled = guideOpen && !guideClosing) { guideClosing = true }
                    BackHandler(enabled = historyOpen && !historyClosing) { historyClosing = true }
                    // transitionSpec 不是 @Composable 作用域，spec 先在组合里取出来
                    val screenEffects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
                    AnimatedContent(
                        targetState = startDone,
                        // 首启开始界面 → 主页：仍只做淡入淡出（方案 §6.5）
                        transitionSpec = {
                            fadeIn(animationSpec = screenEffects) togetherWith
                                fadeOut(animationSpec = screenEffects)
                        },
                        label = "first-launch",
                    ) { started ->
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.background)
                                // 美术模块开启时在底色上叠一层极淡的环境光；关闭时这个修饰符什么都不做
                                .energyAmbient()
                        ) {
                            if (!started) {
                                OnboardingScreen(
                                    firstRun = true,
                                    onDone = {
                                        appCtx.startPermissionDone = true
                                        startDone = true
                                    }
                                )
                            } else {
                                val whitelistProgress = rememberExpandProgress(
                                    target = if (whitelistOpen && !whitelistClosing) 1f else 0f,
                                    onSettled = {
                                        whitelistOpen = false
                                        whitelistClosing = false
                                    }
                                )
                                val guideProgress = rememberExpandProgress(
                                    target = if (guideOpen && !guideClosing) 1f else 0f,
                                    onSettled = {
                                        appCtx.startPermissionDone = true
                                        startDone = true
                                        guideOpen = false
                                        guideClosing = false
                                    }
                                )
                                val historyProgress = rememberExpandProgress(
                                    target = if (historyOpen && !historyClosing) 1f else 0f,
                                    onSettled = {
                                        historyOpen = false
                                        historyClosing = false
                                        historyOrigin = null
                                    }
                                )
                                // 三个二级页不会同时开着，取进度大的那个给下层页做模糊压暗
                                val backdropProgress = remember {
                                    derivedStateOf {
                                        maxOf(whitelistProgress.value, guideProgress.value, historyProgress.value)
                                    }
                                }
                                ExpandBackdrop(progress = backdropProgress) {
                                    MirrorScreen(
                                        onOpenPermissionGuide = { origin ->
                                            guideOrigin = origin
                                            guideClosing = false
                                            guideOpen = true
                                        },
                                        onOpenWhitelist = { origin ->
                                            whitelistOrigin = origin
                                            whitelistClosing = false
                                            whitelistOpen = true
                                        },
                                        onOpenHistory = { origin ->
                                            historyOrigin = origin
                                            historyClosing = false
                                            historyOpen = true
                                        }
                                    )
                                }
                                if (whitelistOpen) {
                                    ExpandablePage(origin = whitelistOrigin, progress = whitelistProgress) {
                                        NotifWhitelistScreen(onBack = { whitelistClosing = true })
                                    }
                                }
                                if (guideOpen) {
                                    ExpandablePage(origin = guideOrigin, progress = guideProgress) {
                                        // 重入引导：不显示「稍后设置」，右上角给关闭按钮；
                                        // 起始步骤落在第一个未完成的权限/设置上（见 OnboardingFlow.initialStep）
                                        OnboardingScreen(firstRun = false, onDone = { guideClosing = true })
                                    }
                                }
                                if (historyOpen) {
                                    ExpandablePage(origin = historyOrigin, progress = historyProgress) {
                                        NotifHistoryScreen(onBack = { historyClosing = true })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * 主页。四个页签（主页 / 日志 / 模块 / 设置）预渲染在同一层里。
 *
 * 两个二级页入口都带回参：被点的那张卡片在窗口里的位置（[Rect]），
 * 二级页就以它为起点「长」到整屏，退回时原路缩回这张卡片。
 */
@Composable
fun MirrorScreen(
    onOpenPermissionGuide: (Rect) -> Unit = {},
    onOpenWhitelist: (Rect) -> Unit = {},
    onOpenHistory: (Rect) -> Unit = {}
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
    // 聊天头像角标总开关（本机意愿，不同步对端）：关掉后不发也不画会话头像角标
    var avatarBadge by remember { mutableStateOf(ctx.notifAvatarBadge) }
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
    // 手动「重新绑定」等完整观察窗仍未连上：在告警里给出直达系统开关的入口
    var rebindFailed by remember { mutableStateOf(false) }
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
        rebindFailed = false
        delay(2200)
        if (NotifListenerService.hasInstance()) {
            rebindMsg = "已重新绑定，监听器在线"
            return@LaunchedEffect
        }
        // 实测系统 bind 完成有约 10s 延迟，先给「等待中」，6s 后再下结论，避免误报失败。
        rebindMsg = "已发出重绑请求，等待系统响应…"
        delay(6000)
        if (NotifListenerService.hasInstance()) {
            rebindMsg = "已重新绑定，监听器在线"
        } else {
            rebindMsg = "仍未连上，请点下方按钮打开通知权限开关，关闭再打开一次"
            rebindFailed = true
        }
    }
    // 监听器恢复在线（或权限被收回）后清掉上次重绑结论：否则下次再掉线时会显示过期的「仍未连上」，
    // 还会继续挂着已经无关的直达按钮
    LaunchedEffect(listenerAlive, freshness, notifAccess) {
        val warning = notifAccess && (!listenerAlive ||
            freshness == NotifGuard.Freshness.DEAD ||
            freshness == NotifGuard.Freshness.NO_INSTANCE)
        if (!warning) {
            rebindMsg = ""
            rebindFailed = false
        }
    }
    var peerLine by remember { mutableStateOf("") }
    var rtt by remember { mutableStateOf(-1L) }
    var batteryOk by remember { mutableStateOf(RomGuide.isBatteryOptimizationIgnored(ctx)) }
    // 「显示在其他应用上层」授权状态：设置页常驻入口用；跟轮询一起刷新，从系统设置返回即可见
    var overlayOk by remember { mutableStateOf(OverlayAccess.isGranted(ctx)) }
    // #17 电量看板卡片的显隐：跟模块设置走，用户在「模块」→「电量看板」里关掉后主页同步退场
    var batteryCardOn by remember { mutableStateOf(batteryCardEnabled(ctx)) }
    // 主页卡片顺序（「设置 → 主页编辑」）：本机偏好、即时生效；读盘在首次组合时做一次，
    // 之后由设置页的编辑回调更新，主页与设置页共用这一份状态，不需要等轮询。
    var homeOrder by remember { mutableStateOf(HomeLayout.load(ctx)) }

    // 音乐控制（§5.8）
    var mediaOn by remember { mutableStateOf(ctx.mediaEnabled) }
    var mediaPresetState by remember { mutableStateOf(ctx.mediaPreset) }
    var mP2s by remember { mutableStateOf(ctx.primaryControlsSecondary) }
    var mS2p by remember { mutableStateOf(ctx.secondaryControlsPrimary) }
    var peerMediaState by remember { mutableStateOf(MediaState()) }
    var localMediaState by remember { mutableStateOf(MediaState()) }
    // 对端「音乐控制」总开关（握手 / 对端推 /media/dir 时更新）。
    // 对端关着时本机控件必须禁用：否则命令发出去会在对端 peerMayControlMe 被静默拒收。
    var peerMediaOn by remember { mutableStateOf(false) }
    // 唤醒对端音乐软件（2026-12-27）：每台手机各自设置「本机允许被对端唤醒的音乐软件」列表
    // （wakeApps = 本机所有，本机设置）；对端经 /media/wake 同步来它自己的列表（peerWakeApps），
    // 本机卡片据此给对端逐个画唤醒按钮；wakeStatus / wakeStatusTone 是最近一次唤醒的结果文案与语气。
    var wakeApps by remember { mutableStateOf(ctx.mediaWakeApps) }
    var peerWakeApps by remember { mutableStateOf(LinkHub.peerWakeApps) }
    var wakeStatus by remember { mutableStateOf(LinkHub.wakeStatus) }
    var wakeStatusTone by remember { mutableStateOf(LinkHub.wakeStatusTone) }
    var wakePickerOpen by remember { mutableStateOf(false) }
    // 首次添加唤醒软件时待确认的应用：非空则弹「允许 DualLink 打开软件？」确认框
    var wakeConsentFor by remember { mutableStateOf<AppEntry?>(null) }
    // 「唤醒权限设置指引」弹窗（按本机 ROM 展示权限步骤 + 跳转设置页）
    var wakeGuideOpen by remember { mutableStateOf(false) }
    // 小米系「后台弹出界面」（MIUIOP 10021）是否已放行：true=已允许、false=拒绝、null=读不到；非小米恒 true
    var miuiBgOk by remember {
        mutableStateOf(if (OverlayAccess.isMiuiFamily()) OverlayAccess.backgroundStartAllowed(ctx) else true)
    }
    // 小米系「锁屏显示」（MIUIOP 10020）是否已放行：熄屏 / 锁屏唤醒需要；口径同上
    var miuiLockOk by remember {
        mutableStateOf(if (OverlayAccess.isMiuiFamily()) OverlayAccess.miuiOpAllowed(ctx, 10020) else true)
    }
    // 「全屏通知」特殊权限是否已授：熄屏 / 锁屏唤醒靠它亮屏（Android 14+；低版本恒 true）
    var fsiOk by remember { mutableStateOf(WakeAlert.canUseFullScreen(ctx)) }

    // 音量滑块的可编辑值。对端回推一次就覆盖本地草稿：这样「拖完 → 对端按档位取整 → 回推」
    // 的过程用户能看见。但**拖动期间不让回推覆盖**：上一条指令的回推（500ms 后到）若正好在
    // 拖动中途落在 volDraft 上，会把用户正拖的值改回旧值，松手发出去的就是旧值（P0 竞态）。
    var volDraft by remember { mutableStateOf(0f) }
    var volDragging by remember { mutableStateOf(false) }
    LaunchedEffect(peerMediaState.vol) {
        if (!volDragging && peerMediaState.vol >= 0) volDraft = peerMediaState.vol.toFloat()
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
            overlayOk = OverlayAccess.isGranted(ctx)
            // 卡片开关可能刚在模块详情页被改过，每轮跟着设置同步一次（读的是 Prefs 门面，开销可忽略）
            batteryCardOn = batteryCardEnabled(ctx)
            peerMediaState = LinkHub.peerMedia
            localMediaState = LinkHub.localMedia
            // 音乐控制的方向是两端共享的（对端改了会通过 /media/dir 同步过来），
            // 所以要跟着持久化值走，不能只靠本地点击事件。
            mediaOn = ctx.mediaEnabled
            peerMediaOn = LinkHub.peerMediaEnabled
            mediaPresetState = ctx.mediaPreset
            mP2s = ctx.primaryControlsSecondary
            mS2p = ctx.secondaryControlsPrimary
            // 唤醒列表：本机设置跟着持久化值刷新，对端列表跟着内存态刷新
            wakeApps = ctx.mediaWakeApps
            peerWakeApps = LinkHub.peerWakeApps
            wakeStatus = LinkHub.wakeStatus
            wakeStatusTone = LinkHub.wakeStatusTone
            // 小米系「后台弹出界面」授权状态（从系统设置页返回后跟着刷新）
            miuiBgOk = if (OverlayAccess.isMiuiFamily()) OverlayAccess.backgroundStartAllowed(ctx) else true
            miuiLockOk = if (OverlayAccess.isMiuiFamily()) OverlayAccess.miuiOpAllowed(ctx, 10020) else true
            fsiOk = WakeAlert.canUseFullScreen(ctx)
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

    // v1.1-beta8（阶段二第 4 项）：底部菜单栏分页。日志面板原本常驻主页底部，
    // 任意界面截图（含日后商店图/README 配图）都会把对端 deviceId 带出去；
    // 独立成页后，主页回归纯状态展示，日志页只在主动查看时出现。
    val tabState = remember { mutableStateOf(0) }
    // 主页是否可见：只给自带轮询的组件（电量看板）用，页面本身不读它
    val homeVisible = remember { derivedStateOf { tabState.value == 0 } }

    // 日志独立成页后，切回「日志」页也要能自动落到底部；只在日志页可见时才滚，
    // 否则每来一条日志都会在隐藏页上跑一段滚动动画，白白占主线程。
    // 读 tabState 的只有这个小组件和胶囊：页面本身不会跟着重组
    LogAutoScroll(tabState = tabState, logs = logs, listState = listState)
    // P-1：模块页内部的二级导航。null 表示停在列表页，非空表示进了某模块详情。
    // 放在 tab 旁边而不是模块页内部：详情页切到别的 tab 再切回来，应当还停在原来那一步，
    // 免得用户以为是「返回」了却要重新点一遍。
    var openedModuleId by remember { mutableStateOf<String?>(null) }
    // 详情页盖在列表上面做容器变换：origin 是被点的那张模块卡片的位置；
    // closing 表示正在缩回那张卡片——缩完才把 openedModuleId 置 null，详情这时才出组合。
    var moduleClosing by remember { mutableStateOf(false) }
    var moduleOrigin by remember { mutableStateOf<Rect?>(null) }
    val moduleProgress = rememberExpandProgress(
        target = if (openedModuleId != null && !moduleClosing) 1f else 0f,
        onSettled = {
            openedModuleId = null
            moduleClosing = false
            moduleOrigin = null
        }
    )
    // 模块详情开着、且模块页此刻看得见时，才让详情接管系统返回手势。
    // 页面是预渲染的，隐藏时仍留在组合里；不加这个条件的话，在别的 tab 上按返回
    // 会把看不见的详情页给弹掉。缩回动画播到一半时也不接管，免得连按两下直接退出应用。
    val moduleDetailBackVisible = remember {
        derivedStateOf { tabState.value == 2 && openedModuleId != null && !moduleClosing }
    }

    // 底栏改成悬浮胶囊后不再占位：页面铺满整屏，胶囊叠在上面，
    // 所以每个页面自己让开系统导航栏，并给底部留出胶囊的余量（[FloatingNavClearance]）。
    val pageModifier = Modifier
        .fillMaxSize()
        .navigationBarsPadding()
        .padding(bottom = FloatingNavClearance)

    Box(Modifier.fillMaxSize()) {
        // 四页预渲染：始终组合 + 按真实尺寸布局 + 已绘制成图层，不可见的挪到屏幕外
        // （既不参与合成，也收不到触摸）。切页只是把目标页挪回原位 —— 没有组合、布局、首绘，
        // 所以点下去画面立刻切换，胶囊吸附动画也不会被换页打断。
        // 模块详情是二级页：系统返回手势由它接管，但只在它真的看得见时（见 [moduleDetailBackVisible]）
        ModuleDetailBackHandler(visibleState = moduleDetailBackVisible) { moduleClosing = true }
        Box(
            Modifier
                .fillMaxSize()
                .offset { IntOffset(if (tabState.value == 2) 0 else ParkedPageOffsetPx, 0) }
                .graphicsLayer { }
        ) {
            // 列表始终留在下面：详情是盖在它上面长出来的，展开时列表整体模糊压暗。
            // refreshKey 让详情关闭时列表重读一遍注册表（模块可能刚被停用/启用）
            ExpandBackdrop(progress = moduleProgress) {
                ModuleListScreen(
                    onOpenModule = { id, origin ->
                        moduleOrigin = origin
                        moduleClosing = false
                        openedModuleId = id
                    },
                    refreshKey = openedModuleId,
                    modifier = pageModifier
                )
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .offset { IntOffset(if (tabState.value == 1) 0 else ParkedPageOffsetPx, 0) }
                .graphicsLayer { }
        ) {
            GatedLogPane(
                tabState = tabState,
                logs = logs,
                listState = listState,
                onRepair = { LinkHub.repairListener(ctx) },
                onClear = {
                    logs.clear()
                    LinkHub.clearLog()
                },
                modifier = pageModifier
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .offset { IntOffset(if (tabState.value == 0) 0 else ParkedPageOffsetPx, 0) }
                .graphicsLayer { }
        ) {
            // 页面内容约 5800px、视口只有 2300px。整页一次性组合（Column + verticalScroll）时，
            // 首屏外的 7 张卡也要在换页那一帧里组合 + 布局 + 首绘，实测那一帧 210ms；
            // 改成 LazyColumn 后换页只组合首屏可见的几块，其余滚动到时再按需组合。
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    // 顶部原来写死 38dp 当状态栏高度，换机型就不准；改成按真实插入边距留白。
                    // 放在滚动区之外：内容滚上去不会压到状态栏图标。
                    .statusBarsPadding()
                    .navigationBarsPadding(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = Spacing.page,
                    end = Spacing.page,
                    top = Spacing.pageTop,
                    bottom = FloatingNavClearance,
                ),
            ) {
        item(key = "home-header") {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.iconText)
            ) {
                // 美术模块开启时在标题前放一枚 energy 标记：两片半透明面交叠，交汇处点亮出第三色
                if (LocalArt.current.enabled) {
                    EnergyMark()
                }
                // 标题跟随 @string/app_name：去掉 M0 阶段标记，之后改软件名只需改 strings.xml
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleLarge)
            }
            // 顶部状态胶囊（方案 §6.3「App 名 + 连接状态胶囊」）：energy 只点亮这一处
            LinkStatusPill(state = linkState, label = stateText(linkState))
        }
        Spacer(Modifier.height(Spacing.tight))
        Text(
            "状态：${stateText(linkState)} ｜ 本机：${btName(adapter)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            "监听器${if (listenerOk) "在线" else "掉线"} ｜ 心跳${if (rtt >= 0) " ${rtt}ms" else " —"}" +
                if (peerLine.isEmpty()) "" else " ｜ $peerLine",
            style = MaterialTheme.typography.labelMedium,
            color = if (listenerOk) MaterialTheme.colorScheme.onSurfaceVariant
            else MaterialTheme.colorScheme.error
        )
        // 阶段三 #9：真活判据独立成行。上面那行说的是「链路侧有没有收到监听器回调」，
        // 这行说的是「监听器此刻到底有没有在收系统通知」——两回事，不能合成一句。
        if (notifAccess) {
            Text(
                freshnessText,
                style = MaterialTheme.typography.labelMedium,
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

        }
        // 主页卡片顺序（「设置 → 主页编辑」）：每张卡片先定义成 @Composable lambda，
        // 再按 homeOrder 依次发射 item —— 顺序是数据，不是写死的 item 调用顺序。
        // 权限提醒卡固定在 header 之后、所有可排序卡片之前，不参与排序。
        val batteryHomeCard: @Composable () -> Unit = {
        // ---------------- 电量看板（#17） ----------------
        // 模块被停用、或卡片开关关掉时整块退场：不在主页留一张空壳卡片
        if (batteryCardOn && ModuleRegistry.isEnabled(ctx, BatteryModule.id)) {
            Spacer(Modifier.height(Spacing.gap))
            BatteryBoardCard(visibleState = homeVisible)
        }

        }
        item(key = "home-permission") {
        // ---------------- 权限 ----------------
        // 三项权限都满足后整卡退场：条件已满足，提示就不该继续占位
        // 记下这张卡在窗口里的位置：权限引导页就以它为起点长到整屏，退回时缩回这里
        var guideCardBounds by remember { mutableStateOf(Rect.Zero) }
        AnimatedVisibility(
            visible = !granted || !notifAccess || !postNotifOk,
            enter = fadeIn(animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()) +
                expandVertically(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()),
            exit = fadeOut(animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()) +
                shrinkVertically(animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec()),
            label = "permission-card",
        ) {
            Spacer(Modifier.height(Spacing.gap))
            SectionCard(
                title = "还需要授权",
                icon = rememberVectorPainter(Icons.Filled.Lock),
                modifier = Modifier.onGloballyPositioned { guideCardBounds = it.boundsInRoot() },
            ) {
                if (!granted) {
                    Button(
                        onClick = { btPermLauncher.launch(requiredBtPermissions()) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(Spacing.iconText))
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
                        Spacer(Modifier.width(Spacing.iconText))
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
                        Spacer(Modifier.width(Spacing.iconText))
                        Text("允许发送通知（镜像必需）")
                    }
                }
                // 权限被永久拒绝（或当初点了「稍后设置」）时的回头路：重新进「开始界面」，
                // 按本机 ROM 给出精确路径与深链
                OutlinedButton(
                    onClick = { onOpenPermissionGuide(guideCardBounds) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(Spacing.iconText))
                    Text("打开权限引导")
                }
            }
        }

        }
        val connectHomeCard: @Composable () -> Unit = {
        // ---------------- 连接 ----------------
        Spacer(Modifier.height(Spacing.gap))
        SectionCard(
            title = "连接",
            icon = painterResource(R.drawable.ic_link),
            trailing = { LinkStatusPill(state = linkState, label = stateText(linkState)) },
        ) {

                // 没授权时列表本来就是空的，这时给「去配对」的提示是误导，只在已授权且确实没有设备时说
                if (granted && devices.isEmpty()) {
                    Text(
                        "暂无已配对设备，请先在系统蓝牙里配对",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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
                            Text(dev.safeName(), style = MaterialTheme.typography.bodyMedium)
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

                // 找手机（#18）：双向、不受角色 / 镜像开关 / 方向影响，只要求链路已连接且模块启用。
                // 放在「连接」卡里是它最快的入口（打开 App 首页即可点），模块详情页里另有带状态的操作卡。
                if (linkState == LinkState.CONNECTED && ModuleRegistry.isEnabled(ctx, FindModule.id)) {
                    var findNote by remember { mutableStateOf("") }
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.iconText)
                    ) {
                        FilledTonalButton(
                            onClick = { findNote = FindModule.ringPeer(ctx) },
                            modifier = Modifier.weight(1f),
                        ) { Text("找手机") }
                        OutlinedButton(
                            onClick = { findNote = FindModule.stopPeer(ctx) },
                            modifier = Modifier.weight(1f),
                        ) { Text("停止响铃") }
                    }
                    if (findNote.isNotEmpty()) {
                        Text(
                            findNote,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }

                // 操作提示从主页最底部上移到「连接」卡内，紧贴按钮更易看到
                Text(
                    "A 机点「监听」→ B 机选中 A 点「连接」→ 触发一条微信通知看对端",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // ---------------- 对端绑定（K-01 应用层准入）----------------
                // 握手时只有信任列表里的 deviceId 才被放行。换对端手机 / 对端恢复出厂后，
                // 本机必须先点一次「解除绑定」，否则旧记录会让新设备一直被拒。
                // 原本是一张独立卡片，并进「连接」卡：绑的是哪台，本来就是连接关系的一部分。
                HorizontalDivider()
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("对端绑定", style = MaterialTheme.typography.titleSmall)
                    OutlinedButton(onClick = {
                        LinkHub.resetPeerBinding(ctx)
                        trustedIds = emptySet()
                        trustedNames = emptyMap()
                    }) { Text("解除绑定") }
                }
                Text(
                    bindingSummary(trustedIds, trustedNames),
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "换备用机、对端恢复出厂或换机后：本机点「解除绑定」，两端重新配对再连接",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
        }

        }
        val roleHomeCard: @Composable () -> Unit = {
        // ---------------- 本机角色（独立卡片，仅调整展示位置，逻辑不变）----------------
        Spacer(Modifier.height(Spacing.gap))
        SectionCard(
            title = "本机角色",
            subtitle = "切换会同步对端设备",
            icon = painterResource(R.drawable.ic_swap_horiz),
        ) {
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
                            // 角色变了会改变「本机能不能控对端音乐」，重新对账媒体权限与本地镜像
                            LinkHub.refreshMediaAccess()
                        }
                    }
                )
        }

        }
        val mirrorHomeCard: @Composable () -> Unit = {
        // ---------------- 通知镜像（方案 §5.6.4 三层）----------------
        // 记下白名单小节在窗口里的位置：白名单二级页以它为起点长到整屏，退回时缩回这里
        var whitelistCardBounds by remember { mutableStateOf(Rect.Zero) }
        Spacer(Modifier.height(Spacing.gap))
        SectionCard(
            title = "通知镜像",
            subtitle = "① 总开关",
            icon = rememberVectorPainter(Icons.Filled.Notifications),
            trailing = {
                Switch(
                    checked = mirror,
                    onCheckedChange = {
                        mirror = it
                        ctx.mirrorEnabled = it
                        LinkHub.pushDirectionConfig(ctx)
                    }
                )
            },
        ) {

                // v1.1-beta7：通知监听「假在线」状态行 —— 只在权限已授予、但监听器实例仍为 null 时出现。
                // v1.1-beta8：并入 NotifGuard 的后台自愈计数，把「自动重试了几次、还在被拦」讲明白。
                // 阶段三 #9：空壳实例（listenerConnected 仍为 true 但连接探针失败）也落进这条告警，
                // 否则页面显示「在线」而实际一条通知都收不到。
                if (notifAccess && (!listenerAlive ||
                        freshness == NotifGuard.Freshness.DEAD ||
                        freshness == NotifGuard.Freshness.NO_INSTANCE)
                ) {
                    // 告警单独占一块 error 容器：原来只是几行红字，夹在开关和方向之间很容易被划过去
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        shape = MaterialTheme.shapes.medium,
                    ) {
                        Column(
                            Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(Spacing.inner)
                        ) {
                            Text(
                                "通知监听未生效，消息无法镜像",
                                style = MaterialTheme.typography.labelLarge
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
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f).padding(end = Spacing.inner)
                                )
                                OutlinedButton(
                                    onClick = {
                                        rebindMsg = "已请求重绑，等待系统响应…"
                                        rebindSeq += 1
                                        NotifListenerService.requestRebind(ctx, "manual")
                                    },
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                                    ),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.onErrorContainer),
                                ) { Text("重新绑定") }
                            }
                            // 手动「重新绑定」等完整观察窗仍失败：直接把系统开关页摆出来，不让用户自己翻设置。
                            // Android 11+ 优先直达本应用的「通知使用权」详情页（ColorOS 17 实测落在
                            // 「设备和应用通知 → DualLink」页，开关「授予通知权限」就在首屏）；打不开退回列表页。
                            if (rebindFailed) {
                                OutlinedButton(
                                    onClick = { openNotifListenerDetail(ctx)?.let { LinkHub.log(it) } },
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                                    ),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.onErrorContainer),
                                ) { Text("打开通知权限开关（关闭再打开）") }
                            }
                            // 连续失败 3 次以上或手动重绑失败：自动重试已经属于碰运气，说明这台 ROM 的策略窗口
                            // 对后台 bind 是硬拦，给一条确定的系统侧出路，别让用户死等。
                            if (guardFailures >= 3 || rebindFailed) {
                                OutlinedButton(
                                    onClick = { RomGuide.openBestSettings(ctx, guide)?.let { LinkHub.log(it) } },
                                    modifier = Modifier.fillMaxWidth(),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                                    ),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.onErrorContainer),
                                ) { Text("去放行自启动 / 后台运行") }
                            }
                        }
                    }
                }

                Text(
                    "② 同步方向",
                    style = MaterialTheme.typography.labelMedium,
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
                        style = MaterialTheme.typography.bodySmall,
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
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.tight)) {
                        Text(
                            "③ 单方向开关",
                            style = MaterialTheme.typography.labelMedium,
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
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                // 聊天头像角标总开关：关掉后本机不再提取/传输会话头像，收通知也不画头像角标
                // （来源 App 图标保留）；本机偏好，不同步对端。
                SwitchRow("显示聊天头像角标", avatarBadge) {
                    avatarBadge = it
                    ctx.notifAvatarBadge = it
                }
                Text(
                    "关闭后本机不提取、不显示聊天会话头像，只保留来源 App 图标",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Text(
                    if (mirror) "当前：${activeDirection(myRole, p2s, s2p)}" else "已关闭，通知不再同步",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )

                // 消息同步应用白名单（v1.1-beta5）：只决定「哪些应用的通知发给对端」，本机通知栏照旧；
                // 开关关闭时行为等同 beta4。原先是一张独立卡片，并入本卡：它本来就是通知镜像的筛选条件。
                HorizontalDivider()
                Column(
                    modifier = Modifier.onGloballyPositioned { whitelistCardBounds = it.boundsInRoot() },
                    verticalArrangement = Arrangement.spacedBy(Spacing.tight)
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("消息同步应用", style = MaterialTheme.typography.titleSmall)
                        StatusTag(if (wlEnabled) "仅同步所选 $wlCount 个" else "全部同步")
                    }
                    Text(
                        "选择哪些应用的通知才镜像到另一台手机，本机通知栏照旧",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FilledTonalButton(
                        onClick = { onOpenWhitelist(whitelistCardBounds) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.AutoMirrored.Filled.List, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("选择要同步的应用")
                    }
                }
        }

        }
        val mediaHomeCard: @Composable () -> Unit = {
        // ---------------- 音乐播放控制（方案 §5.8）----------------
        // 和上面的通知镜像**完全独立**：另一套开关、另一套方向、另一套持久化键。
        // 本机是否允许控制对端音乐统一用 mediaControlBlock 判定：不可控时卡片不再把对端
        // 播放状态渲染成「正在播放 + 暂停键」，而是显示被拦下的原因（避免看起来被锁在播放态）。
        val mediaBlock = if (linkState == LinkState.CONNECTED) {
            mediaControlBlock(myRole, mediaOn, mP2s, mS2p, peerMediaOn)
        } else {
            null
        }
        val mediaAllowed = mediaBlock == MediaControlBlock.ALLOWED
        Spacer(Modifier.height(Spacing.gap))
        SectionCard(
            title = "音乐控制",
            icon = painterResource(R.drawable.ic_music_note),
            trailing = {
                Switch(
                    checked = mediaOn,
                    onCheckedChange = {
                        mediaOn = it
                        ctx.mediaEnabled = it
                        LinkHub.pushMediaDirectionConfig(ctx)
                    }
                )
            },
        ) {

                Text(
                    // 未连接时不报具体播放状态；连上但不允许控制对端音乐时，只报被拦下的原因，
                    // 不把对端最后上报的「正在播放」当成当前可操作状态展示。
                    when {
                        mediaBlock == null -> "对端播放控制"
                        mediaAllowed -> mediaStatusLabel(peerMediaState)
                        mediaBlock == MediaControlBlock.LOCAL_DISABLED -> "音乐控制已关闭"
                        mediaBlock == MediaControlBlock.PEER_DISABLED -> "对端未开启音乐控制"
                        else -> "当前方向不允许本机控制对端"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    when {
                        mediaBlock == null -> "未连接"
                        mediaAllowed -> mediaLine(peerMediaState)
                        mediaBlock == MediaControlBlock.LOCAL_DISABLED -> "开启总开关后才能控制对端播放"
                        mediaBlock == MediaControlBlock.PEER_DISABLED -> "需对端打开「音乐控制」后才能查看与操作"
                        else -> "可调整控制方向或本机角色后再试"
                    },
                    style = MaterialTheme.typography.bodyMedium
                )

                MediaTransportRow(
                    // 不允许控制时播放键不能停在「暂停」图标上（否则看起来一直处在播放态）
                    playing = mediaAllowed && peerMediaState.playing,
                    enabled = mediaAllowed,
                    onPrev = { LinkHub.sendMediaCmd(ctx, MediaAction.PREV) },
                    onToggle = { LinkHub.sendMediaCmd(ctx, MediaAction.TOGGLE) },
                    onNext = { LinkHub.sendMediaCmd(ctx, MediaAction.NEXT) }
                )

                // 音量：调的是**对端手机的媒体音量**（系统音频流），不是播放器内部的音量条。
                // 只在拖动结束时发命令 —— 拖动中每帧都发会把链路打满，而系统音量档位本来就很粗，
                // 中间态没有意义。没有活动播放会话也能调（先把对端音量摆好再放歌是常见操作）。
                val canSetVolume = mediaAllowed
                Text(
                    // 百分比跟随草稿值：拖动滑块时实时变化；对端尚未上报时保持原提示
                    when {
                        mediaBlock != null && !mediaAllowed -> "对端音量（未允许控制时不可调）"
                        peerMediaState.vol < 0 -> "对端音量（对端尚未上报）"
                        else -> "对端音量 ${volDraft.toInt()}%"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                // ±1 档放在音量条左右两侧：和耳机线控走同一条系统音频流，每次正好一格。
                // 为什么滑块之外还要这一组 —— 滑块是百分比、落到档位要四舍五入，
                // 只想「轻一点」时拖滑块常常一下跳两格，按档微调才是音量键的手感。
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilledTonalButton(
                        onClick = { LinkHub.sendMediaCmd(ctx, MediaAction.VOL_DOWN) },
                        enabled = canSetVolume
                    ) { Text("−1") }
                    Slider(
                        value = volDraft,
                        onValueChange = {
                            volDragging = true
                            volDraft = it
                        },
                        onValueChangeFinished = {
                            volDragging = false
                            if (!LinkHub.sendMediaCmd(ctx, MediaAction.SET_VOLUME, volDraft.toInt())) {
                                // 没发出去（密钥协商中 / 对端开关关了等）：回到对端当前值，别让滑块停在假目标上
                                if (peerMediaState.vol >= 0) volDraft = peerMediaState.vol.toFloat()
                            }
                        },
                        valueRange = 0f..100f,
                        modifier = Modifier.weight(1f),
                        enabled = canSetVolume
                    )
                    FilledTonalButton(
                        onClick = { LinkHub.sendMediaCmd(ctx, MediaAction.VOL_UP) },
                        enabled = canSetVolume
                    ) { Text("+1") }
                }

                // 唤醒对端音乐软件（2026-12-27）：对端没打开音乐 App 时没有 MediaSession，
                // 播放键点了也没反应；这里一键让对端把某个音乐软件拉到前台，等它建立会话后
                // 上面那排播放控件就能正常用。两端各自设置「本机允许被对端唤醒的软件」：
                // 本机列表只决定对端卡片上能点哪些按钮；对端列表决定本机这里画哪些按钮。
                // 对端允许本机唤醒的应用：一行三个、按钮上只写应用名（名字优先用本机解析的同包名应用名）。
                val peerWakeRows = remember(peerWakeApps) {
                    peerWakeApps.map { it.pkg to MediaWake.resolveLabel(ctx, it.pkg, it.app).ifEmpty { it.pkg } }
                }
                Text(
                    "唤醒对端音乐软件",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (peerWakeRows.isEmpty()) {
                    Text(
                        if (linkState == LinkState.CONNECTED) "对端未共享可唤醒的音乐软件"
                        else "连接后可唤醒对端音乐软件",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.tight)) {
                        peerWakeRows.chunked(3).forEach { rowItems ->
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowItems.forEach { (pkg, label) ->
                                    FilledTonalButton(
                                        onClick = { LinkHub.sendMediaWake(ctx, pkg) },
                                        // 与播放/音量同一套权限闸：本机不能控制对端时唤醒同样禁用
                                        enabled = mediaAllowed,
                                        modifier = Modifier.weight(1f),
                                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                    ) {
                                        Text(
                                            label,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                }
                                // 不足三个时补空位，避免最后一行按钮被拉宽
                                repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
                if (wakeStatus.isNotEmpty()) {
                    Text(
                        wakeStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = when {
                            wakeStatusTone > 0 -> MaterialTheme.colorScheme.primary
                            wakeStatusTone < 0 -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                // 本机可被对端唤醒的设置：本机所有、单向同步给对端画按钮
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "本机允许被对端唤醒",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            if (wakeApps.isEmpty()) "未设置：对端无法唤醒本机任何音乐软件"
                            else wakeApps.joinToString("、") { it.app.ifEmpty { it.pkg } },
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    OutlinedButton(onClick = { wakePickerOpen = true }) {
                        Text(if (wakeApps.isEmpty()) "设置" else "修改")
                    }
                }
                // 后台 / 熄屏被唤醒的系统权限提示（2026-12-27 实测）：本机 DualLink 在后台时 startActivity 会被
                // 系统静默拦截——所有 ROM 要「显示在其他应用的上层」；熄屏 / 锁屏还要「全屏通知」才能亮屏；
                // 小米/Redmi 还需「后台弹出界面」与「锁屏显示」。只在本机列表非空（确实要用唤醒）时提示；已满足项不显示。
                if (wakeApps.isNotEmpty()) {
                    if (!overlayOk) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "后台唤醒需要允许「显示在其他应用的上层」，否则本机在后台时会被系统拦截",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = { OverlayAccess.openSettings(ctx) }) { Text("去开启") }
                        }
                    }
                    if (!fsiOk) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "熄屏 / 锁屏唤醒需要开启「全屏通知」权限，否则熄屏时无法亮屏",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = {
                                runCatching { ctx.startActivity(WakeAlert.settingsIntent(ctx)) }
                            }) { Text("去开启") }
                        }
                    }
                    if (miuiBgOk != true || miuiLockOk != true) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "小米 / Redmi 还需在权限管理里允许「后台弹出界面」与「锁屏显示」，否则后台 / 锁屏唤醒会被拦截",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = {
                                runCatching { ctx.startActivity(OverlayAccess.backgroundStartIntent(ctx)) }
                            }) { Text("去开启") }
                        }
                    }
                    // 非小米 ROM 的私有权限（后台弹出界面 / 关联启动 / 锁屏显示等）叫法各异、App 读不到状态，
                    // 给一个按本机 ROM 显示的设置指引入口（RomGuide 识别 11 种 ROM + 候选设置页跳转）。
                    TextButton(
                        onClick = { wakeGuideOpen = true },
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text(
                            "唤醒权限设置指引（按本机 ROM）",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }

                // 耳机流转（2026-12-27）：按需求放在「控制方向」上方；仅当任一端连着蓝牙耳机时出现
                // （本机连着 → 切到对端；对端经 /audio/state 上报连着 → 拉到本机）。
                HomeAudioHandoverBlock()

                Text(
                    "控制方向",
                    style = MaterialTheme.typography.labelMedium,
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
                        style = MaterialTheme.typography.bodySmall,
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
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.tight)) {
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
                    // 旧实现两个分支的文案写反了：允许控制时显示「本机可以被对端控制播放」，
                    // 不允许时反而显示「本机可以控制对端播放」。现在统一按 mediaBlock 给出真实结论。
                    when {
                        !mediaOn -> "已关闭：两端都不能互相控制播放"
                        mediaBlock == null -> "连接后可控制对端播放"
                        mediaAllowed -> "本机可以控制对端播放"
                        mediaBlock == MediaControlBlock.PEER_DISABLED ->
                            "对端未开启音乐控制，本机暂时不能控制对端播放"
                        else -> "本机不能控制对端播放（当前控制方向不允许）"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
                // 总开关是「本机意愿」，故意不跟对端同步 —— 但不一致时命令会被静默拒收，
                // 必须在界面上说清楚，否则用户只会觉得「点了没反应」。
                if (linkState == LinkState.CONNECTED && peerMediaOn != mediaOn) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Spacing.iconText)
                    ) {
                        Icon(
                            Icons.Filled.Warning,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.error
                        )
                        Text(
                            "对端音乐控制开关是「${if (peerMediaOn) "开" else "关"}」" +
                                "，与本机不一致时本机控制已禁用（指令会被对端拒收）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Text(
                    "本机：" + mediaLine(localMediaState),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
        }

        // 「本机允许被对端唤醒的音乐软件」多选弹窗：勾选即保存并同步给对端（最多 MEDIA_WAKE_MAX_APPS 个）
        if (wakePickerOpen) {
            MediaWakePickerDialog(
                apps = remember { loadLaunchableApps(ctx) },
                selected = wakeApps,
                onToggle = { app ->
                    val cur = ctx.mediaWakeApps
                    when {
                        // 取消勾选直接生效（收回授权随时可以）
                        cur.any { it.pkg == app.pkg } -> {
                            val next = cur.filterNot { it.pkg == app.pkg }
                            ctx.mediaWakeApps = next
                            wakeApps = next
                            LinkHub.pushMediaWakeConfig(ctx)
                        }
                        // 已满：弹窗里已提示，这里不再加
                        cur.size >= MEDIA_WAKE_MAX_APPS -> Unit
                        // 第一次添加：先确认「允许 DualLink 打开软件」，同意后才保存（见下方确认框）
                        !ctx.mediaWakeConsentOk -> wakeConsentFor = app
                        else -> {
                            val next = cur + MediaWakeApp(app.pkg, app.label)
                            ctx.mediaWakeApps = next
                            wakeApps = next
                            LinkHub.pushMediaWakeConfig(ctx)
                        }
                    }
                },
                onDismiss = { wakePickerOpen = false },
            )
        }
        // 首次添加唤醒软件时的确认框：只弹一次（确认后记 mediaWakeConsentOk），取消不写入
        wakeConsentFor?.let { app ->
            AlertDialog(
                onDismissRequest = { wakeConsentFor = null },
                title = { Text("允许 DualLink 打开软件？") },
                text = {
                    Text(
                        "允许后，对端 DualLink 收到唤醒请求时可以打开本机「${app.label}」；" +
                            "只限你在本机列表里勾选的应用，取消勾选即收回授权。"
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        val cur = ctx.mediaWakeApps
                        if (cur.none { it.pkg == app.pkg } && cur.size < MEDIA_WAKE_MAX_APPS) {
                            val next = cur + MediaWakeApp(app.pkg, app.label)
                            ctx.mediaWakeApps = next
                            wakeApps = next
                            ctx.mediaWakeConsentOk = true
                            LinkHub.pushMediaWakeConfig(ctx)
                        }
                        wakeConsentFor = null
                    }) { Text("允许") }
                },
                dismissButton = {
                    TextButton(onClick = { wakeConsentFor = null }) { Text("取消") }
                },
            )
        }

        // 「唤醒权限设置指引」：按本机 ROM（RomGuide 识别 11 种）列出要开的开关，并给候选设置页跳转
        if (wakeGuideOpen) {
            val guide = remember { RomGuide.wakeGuide(ctx) }
            AlertDialog(
                onDismissRequest = { wakeGuideOpen = false },
                title = { Text("唤醒权限指引 · ${guide.rom.label}") },
                text = {
                    Column(
                        Modifier.verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        guide.steps.forEachIndexed { i, s ->
                            Text("${i + 1}. $s", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        RomGuide.openBestSettings(ctx, guide)
                        wakeGuideOpen = false
                    }) { Text("打开设置页") }
                },
                dismissButton = {
                    TextButton(onClick = { wakeGuideOpen = false }) { Text("关闭") }
                },
            )
        }

        }
        // 历史消息：卡片本身读 NotifRenderer 的会话快照并用 historyVersion 感知新消息，
        // 折叠在这层 lambda 里，新通知到达只重组这张卡，不牵动整页。
        val historyHomeCard: @Composable () -> Unit = {
            NotifHistoryCard(onOpen = onOpenHistory)
        }
        // 按「设置 → 主页编辑」保存的顺序发射卡片；key 用卡片 id，调序时各卡片状态跟着卡片走。
        homeOrder.forEach { card ->
            item(key = "home-card-${card.id}") {
                when (card) {
                    HomeCard.BATTERY -> batteryHomeCard()
                    HomeCard.CONNECT -> connectHomeCard()
                    HomeCard.ROLE -> roleHomeCard()
                    HomeCard.MIRROR -> mirrorHomeCard()
                    HomeCard.MEDIA -> mediaHomeCard()
                    HomeCard.HISTORY -> historyHomeCard()
                }
            }
        }
        item(key = "home-footer") {
        Spacer(Modifier.height(Spacing.gap))

        // 主页最底部：两句产品文案（操作提示已上移到「连接」卡内）
        HorizontalDivider()
        Text(
            "云飞：「其实人是可以带两台手机的」",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Normal,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = Spacing.inner).fillMaxWidth(),
            textAlign = TextAlign.Center
        )
        Text(
            "你的第二部手机，何必是苹果",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Normal,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = Spacing.tight).fillMaxWidth(),
            textAlign = TextAlign.Center
        )
        }   // 整页先包成一个 item，下一步按块拆成多个
            }   // 主页列表结束
        }
        Box(
            Modifier
                .fillMaxSize()
                .offset { IntOffset(if (tabState.value == 3) 0 else ParkedPageOffsetPx, 0) }
                .graphicsLayer { }
        ) {
            SettingsPane(
                batteryOk = batteryOk,
                overlayOk = overlayOk,
                guide = guide,
                homeOrder = homeOrder,
                onHomeOrderChange = { next ->
                    homeOrder = next
                    HomeLayout.save(ctx, next)
                },
            )
        }

        // 底部菜单栏：主页 / 日志（v1.1-beta8 阶段二第 4 项）/ 模块（P-1）/ 设置。
        // 做成悬浮胶囊叠在页面之上，不再占掉一整条高度；各页面在底部留了 [FloatingNavClearance]。
        FloatingPillNavBar(
            selectedTabState = tabState,
            onSelect = { tabState.value = it },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = Spacing.gap),
        )

        // 模块详情：盖在胶囊之上（整屏二级页不该露出底栏），从被点的模块卡片长到整屏。
        // 离开模块页时跟着列表一起挪到屏幕外，切回来还停在原来那一步。
        Box(
            Modifier
                .fillMaxSize()
                .offset { IntOffset(if (tabState.value == 2) 0 else ParkedPageOffsetPx, 0) }
        ) {
            val openId = openedModuleId
            if (openId != null) {
                ExpandablePage(origin = moduleOrigin, progress = moduleProgress) {
                    ModuleDetailScreen(
                        moduleId = openId,
                        onBack = { moduleClosing = true },
                        modifier = pageModifier
                    )
                }
            }
        }
    }
}

/**
 * 二级页的系统返回：只在它真的看得见时才接管。
 *
 * 页面是预渲染的，隐藏时仍留在组合里；返回手势必须按「此刻看得见什么」来响应，
 * 所以把判断收在这个小组件里读，页面本身不读 tabState，切页时不会跟着重组。
 */
@Composable
private fun ModuleDetailBackHandler(visibleState: State<Boolean>, onBack: () -> Unit) {
    BackHandler(enabled = visibleState.value) { onBack() }
}

/**
 * 二级页「从入口卡片长到整屏」的进度：0 = 缩在入口卡片的位置，1 = 铺满整屏。
 *
 * [target] 只会是 0f / 1f。回到 0 并播完时调 [onSettled]，由调用方在这一刻才把二级页
 * 从组合里摘掉——摘早了就成了硬切，容器没有地方缩回去。
 *
 * 返回的是 [State] 而不是值：进度只在 layout / draw 阶段被读，动画每一帧不会触发重组。
 */
@Composable
private fun rememberExpandProgress(target: Float, onSettled: () -> Unit): State<Float> {
    val animatable = remember { Animatable(0f) }
    // spec 必须在组合里取：LaunchedEffect 的块不是 @Composable 作用域。
    // 容器要从一张卡片长到整屏，尺度大，用慢档的空间弹簧才看得清过程；
    // 默认档在这个尺度上显得仓促，像硬切。
    val spec = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    LaunchedEffect(target) {
        // 先空等一帧：二级页第一帧要按整屏尺寸把内容量一遍、画一遍，
        // 这段时间不能算进动画里，否则慢机器上弹簧一上来就被推到终点，看起来像硬切
        withFrameNanos { }
        animatable.animateTo(target, animationSpec = spec)
        if (target == 0f) onSettled()
    }
    return remember { derivedStateOf { animatable.value.coerceIn(0f, 1f) } }
}

/**
 * 把进度在 [start, end] 这一段映射成 0→1 的平滑曲线（两端速度为 0）。
 *
 * 直接拿进度做线性淡入的话，容器前半段内容已经很清楚、后半段才长开，观感是「内容先到、容器后到」；
 * 走平滑曲线并把内容压到后半段，才是「容器先长开、内容随后浮现」。
 */
private fun smoothRange(p: Float, start: Float, end: Float): Float {
    val t = ((p - start) / (end - start)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * 展开式二级页的容器：位置与尺寸从 [origin]（被点的入口卡片在窗口里的位置）插值到整屏，
 * 圆角随之收平，退回时原路缩回那张卡片。
 *
 * 内容永远按整屏尺寸只测一次，容器只是把它裁出来，所以动画全程不重排；
 * 进度只在 offset / layout / draw 阶段读，页面本身不重组。
 *
 * @param origin 入口卡片位置；null 时退化成整屏淡入（拿不到位置时的兜底）
 */
@Composable
private fun ExpandablePage(
    origin: Rect?,
    progress: State<Float>,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val background = MaterialTheme.colorScheme.background
    Box(
        modifier
            .fillMaxSize()
            // 只在容器还没铺满（展开/回缩中）时吃掉触摸：那时点在容器外面不能穿到下面那一页。
            // 铺满之后必须一律放手——父节点抢在页内 scrollable 判定 touch slop 之前 consume，
            // 会让 verticalScroll 的拖拽当场被取消，表现就是慢速轻扫时二级页纹丝不动、
            // 非要快速甩一下才滚得动。
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        if (progress.value < 0.999f) {
                            event.changes.forEach { it.consume() }
                        }
                    }
                }
            }
    ) {
        Box(
            Modifier
                // 容器左上角：从卡片左上角滑到屏幕左上角
                .offset {
                    val p = progress.value
                    val from = origin
                    if (from == null) IntOffset.Zero
                    else IntOffset((from.left * (1f - p)).roundToInt(), (from.top * (1f - p)).roundToInt())
                }
                // 圆角裁剪与底色必须夹在 offset 和 layout 之间：这样它们才挂在「容器」这个节点上
                // （尺寸就是下面的 w×h、位置就是上面的 left/top）。放到 layout 之后就挂到
                // 整屏内容节点上了，容器长不起来，只会整屏淡入。
                .graphicsLayer {
                    val p = progress.value
                    shape = RoundedCornerShape(24.dp * (1f - p))
                    clip = true
                }
                .drawBehind {
                    // 容器自己的底色：先长出来，内容随后淡入
                    drawRect(background, alpha = smoothRange(progress.value, 0f, 0.4f))
                }
                .layout { measurable, constraints ->
                    val fullW = constraints.maxWidth
                    val fullH = constraints.maxHeight
                    // 内容按整屏测一次，之后只改摆放位置
                    val placeable = measurable.measure(Constraints.fixed(fullW, fullH))
                    val p = progress.value
                    val from = origin
                    val left = if (from == null) 0f else from.left * (1f - p)
                    val top = if (from == null) 0f else from.top * (1f - p)
                    val right = if (from == null) fullW.toFloat() else from.right + (fullW - from.right) * p
                    val bottom = if (from == null) fullH.toFloat() else from.bottom + (fullH - from.bottom) * p
                    layout(
                        (right - left).roundToInt().coerceAtLeast(1),
                        (bottom - top).roundToInt().coerceAtLeast(1)
                    ) {
                        placeable.place(-left.roundToInt(), -top.roundToInt())
                    }
                }
        ) {
            Box(
                Modifier.graphicsLayer {
                    alpha = smoothRange(progress.value, 0.25f, 0.85f)
                }
            ) {
                content()
            }
        }
    }
}

/**
 * 二级页展开时的下层页：整体模糊 + 压暗，让上面的容器更立体。
 *
 * 进度只在 draw 阶段读，[content] 不会被重组。
 */
@Composable
private fun ExpandBackdrop(
    progress: State<Float>,
    content: @Composable () -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                val p = progress.value
                // RenderEffect 只在 Android 12（API 31）以后有；低版本只压暗不模糊
                renderEffect = if (p > 0.01f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val radius = 12.dp.toPx() * smoothRange(p, 0f, 0.7f)
                    BlurEffect(radius, radius, TileMode.Clamp)
                } else {
                    null
                }
            }
    ) {
        content()
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind { drawRect(Color.Black, alpha = 0.3f * smoothRange(progress.value, 0f, 0.7f)) }
        )
    }
}

/**
 * 页面底部要给悬浮胶囊留出的余量：胶囊自身约 60dp + 与屏幕底边的间距。
 *
 * 底栏不再占位，页面内容会铺到胶囊下面，所以每个页面都要在底部留这么多，
 * 否则最后一张卡片 / 最后一行日志会被胶囊盖住。
 */
private val FloatingNavClearance = 80.dp

/**
 * 预渲染的页面挪到屏幕外这么远（px）：既不参与合成，也收不到触摸。
 * 挪走只是改摆放位置，图层里的绘制结果原样留着，挪回来不需要重画。
 */
private const val ParkedPageOffsetPx = -100_000

/** 胶囊里每一项的宽度。各项等宽，滑块才能按「第几项」直接换算位移。 */
private val NavItemWidth = 72.dp

/**
 * 错位收敛的距离尺度（单位：项）。手指走过这么远，起手错位衰减到约 37%。
 * 取一格：起手时滑块速度不低于手指的 50%，不会吸住；两格之内基本对准手指。
 */
private const val CatchUpDistance = 1f

/**
 * 一次拖动的映射参数。只在手势回调里读写，用普通字段而不是状态，避免每帧触发重组。
 *
 * 起手时手指位置 [f0] 与滑块位置 [start] 之间有一段错位 [gap0]。直接让滑块对准手指，会在
 * 起手时跳一下，在两端还会被夹住不动（吸住）；一直保留错位又会让滑块始终落在手指后面。
 * 这里让错位随手指走过的距离指数收敛：手指一动滑块就动，同时平滑追上并对准手指。
 */
private class PillDrag {
    /** 起手时滑块的位置（单位：项） */
    var start = 0f

    /** 起手时手指的位置（单位：项，未夹到两端） */
    var f0 = 0f

    /** 起手时手指与滑块的错位（单位：项）：手指在滑块右边为正 */
    var gap0 = 0f

    /** 手指按在别的格上：错位按时间收到 0，滑块滑到手指下 */
    var glide = false
}

/**
 * 悬浮胶囊底栏：四项等宽并排，选中底只有一份，切换时在四项之间滑过去。
 *
 * 原来用的是整条 NavigationBar（占满屏宽、固定 80dp 高）。改成胶囊后它叠在页面之上，
 * 形状、阴影与选中态都在这里定，页面只负责让开它（[FloatingNavClearance]）。
 *
 * 选中方式有两种：点某一项；在胶囊上横向拖动，滑块整段跟手，松手落到最近的一项。
 * 起手不跳也不吸：滑块从当前位置出发，一格之内追上并对准手指，之后 1:1 跟手。
 * 图标与文案全部由调用方传入，本组件不碰任何业务状态。
 */
@Composable
private fun FloatingPillNavBar(
    selectedTabState: State<Int>,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    // 在自己作用域里读选中项：选中项一变只重组胶囊，不会把同一作用域里的页面带着重组
    val selectedTab = selectedTabState.value
    val items = listOf(
        rememberVectorPainter(Icons.Filled.Home) to "主页",
        rememberVectorPainter(Icons.AutoMirrored.Filled.List) to "日志",
        // P-1：模块页。放在「日志」右侧而不是插在主页与日志之间，
        // 是为了不让「主页 / 日志」这两个高频入口的位置发生位移。
        painterResource(R.drawable.ic_apps) to "模块",
        // 保活 / 省电设置 / 兼容性自检三块从主页挪到这里：低频、排查时才看，不占主页首屏
        rememberVectorPainter(Icons.Filled.Settings) to "设置",
    )
    val count = items.size
    var barWidthPx by remember { mutableFloatStateOf(0f) }
    // 拖动中的连续位置（单位：第几项，可为小数），null 表示没在拖
    var dragPos by remember { mutableStateOf<Float?>(null) }
    // 松手后由它吸附到目标项；拖动中滑块直接读 dragPos（零延迟），不走弹簧
    val indicator = remember { Animatable(selectedTab.toFloat()) }
    // 松手 / 取消时先把它同步到松手位置，再自增它触发下面的吸附动画
    var settleSeq by remember { mutableStateOf(0) }
    // 吸附规格：欠阻尼弹簧（阻尼比 0.5）。切页时滑块冲过目标位约 16% 再弹回来，
    // 约 360ms 停稳。M3 默认弹簧回弹太弱（实测只冲过 6%），手感不够 Q 弹
    val settleSpec = spring<Float>(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = 500f)
    // 滑块动画只由这一处发起。拖动还没放掉时不启动；初速度固定为 0，不沿用上一次动画
    // 被中断时留下的速度——否则松手瞬间会冲过头再弹回来
    LaunchedEffect(selectedTab, settleSeq) {
        if (dragPos == null) {
            indicator.animateTo(selectedTab.toFloat(), settleSpec, initialVelocity = 0f)
        }
    }
    // 手指与滑块的错位（单位：项）：手指在滑块右边为正。只在「手指按在别的格上」时用到。
    // gapAnim 只负责把错位从初值动画到 0；手势里读的是同步的 gap，避免起手第一帧读到旧值
    var gap by remember { mutableFloatStateOf(0f) }
    val gapAnim = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val drag = remember { PillDrag() }
    // 手指按在别的格上时，滑块滑到手指下用的规格：临界阻尼（不回弹）、约 160ms。
    // 再快就成了瞬间吸过去；再慢则手指已经拖走，滑块还在路上
    val glideSpec = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 900f)
    // 拖动中前景色按「离手指最近的那一项」预览，松手才真正切页。
    // 这几个派生值都用 derivedStateOf 包住：拖动时 dragPos 每帧都变，但只有「最近项」「是否在拖」
    // 「是否按住」真的变了才让胶囊重组；滑块位移由 offset 在布局阶段完成，不进重组
    val activeIndex by remember(selectedTab) {
        derivedStateOf { dragPos?.roundToInt()?.coerceIn(0, count - 1) ?: selectedTab }
    }
    val dragging by remember { derivedStateOf { dragPos != null } }
    // 按下反馈：每一项各带一个 interactionSource，按住哪一项由这里统一读出来。
    val interactionSources = remember { List(count) { MutableInteractionSource() } }
    val pressedStates = interactionSources.map { it.collectIsPressedAsState() }
    val pressedAny by remember { derivedStateOf { pressedStates.any { it.value } } }
    // 滑块：手指只要按在胶囊上（不管按在哪一格、有没有开始拖）就保持放大，
    // 跟着手指一路走完全程，松手才收回
    val indicatorScale by animateFloatAsState(
        targetValue = if (dragging || pressedAny) 1.06f else 1f,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "nav-indicator-press",
    )

    // 胶囊底不用 Surface：它会把内容裁到胶囊轮廓里，滑块冲过边缘时会被切掉一半。
    // 阴影的 clip 也要关掉，滑块才能完整地弹到胶囊外面
    val art = LocalArt.current
    val energy = LocalEnergy.current
    val capsuleShape = RoundedCornerShape(percent = 50)
    Box(
        modifier = modifier
            .shadow(elevation = 6.dp, shape = capsuleShape, clip = false)
            .background(
                // 美术模块开启：胶囊改成半透明层。底栏是浮在滚动内容上面的，
                // 透明度收得很高——内容从底下透出来会跟底栏自己的图标文字打架
                if (art.enabled) {
                    MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                capsuleShape,
            )
    ) {
        Box(
            modifier = Modifier
                .padding(horizontal = 6.dp, vertical = 6.dp)
                .onSizeChanged { barWidthPx = it.width.toFloat() }
                // 在胶囊上横向拖动：滑块整段跟手（不吸附），松手才落到最近的一项。
                // 点按仍由各项自己的 selectable 处理，拖动超过触摸阈值后由这里接管。
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragStart = { pos ->
                            val itemWidth = barWidthPx / count
                            if (itemWidth <= 0f) return@detectHorizontalDragGestures
                            val f0 = pos.x / itemWidth - 0.5f
                            val start = indicator.value
                            drag.f0 = f0
                            drag.start = start
                            drag.gap0 = f0 - start
                            dragPos = start
                            if (abs(drag.gap0) <= 0.5f) {
                                // 手指就在滑块这一格上：不跳、不吸。错位随手指走过的距离平滑收敛，
                                // 滑块一边跟手一边追上手指
                                drag.glide = false
                            } else {
                                // 手指按在别的格上：错位按时间收到 0，滑块滑到手指下，再 1:1 跟手
                                drag.glide = true
                                gap = drag.gap0
                                scope.launch {
                                    gapAnim.snapTo(gap)
                                    gapAnim.animateTo(0f, glideSpec) { gap = value }
                                }
                            }
                        },
                        onHorizontalDrag = { change, _ ->
                            val itemWidth = barWidthPx / count
                            if (itemWidth <= 0f) return@detectHorizontalDragGestures
                            val f = change.position.x / itemWidth - 0.5f
                            // 错位按手指走过的距离指数收敛：手指一动滑块就动（不会吸在原格上），
                            // 之后越来越对准手指。收敛过程中滑块速度平滑过渡，没有突变
                            val effGap = if (drag.glide) {
                                gap
                            } else {
                                // 收敛距离随起手错位放大：错位再大，滑块速度也不超过手指的 1.25 倍，
                                // 否则手指一点抖动都会被放大成滑块的一次回跳
                                val catchUp = maxOf(CatchUpDistance, 4f * abs(drag.gap0))
                                drag.gap0 * exp(-abs(f - drag.f0) / catchUp)
                            }
                            dragPos = (f - effGap).coerceIn(0f, (count - 1).toFloat())
                        },
                        onDragEnd = {
                            val finalPos = dragPos ?: return@detectHorizontalDragGestures
                            onSelect(finalPos.roundToInt().coerceIn(0, count - 1))
                            // 先把滑块同步到松手位置，再放掉 dragPos 并触发吸附动画。拖动中滑块读的是
                            // dragPos，松手后改读 indicator；不同步的话，滑块会在松手那一帧闪回旧位置
                            scope.launch {
                                indicator.snapTo(finalPos)
                                dragPos = null
                                settleSeq++
                            }
                        },
                        onDragCancel = {
                            val finalPos = dragPos ?: return@detectHorizontalDragGestures
                            scope.launch {
                                indicator.snapTo(finalPos)
                                dragPos = null
                                settleSeq++
                            }
                        },
                    )
                }
        ) {
            // 选中底：整条只有一份。matchParentSize 让它不参与撑高，尺寸取 Row 的实际高度。
            Box(Modifier.matchParentSize()) {
                Box(
                    Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxWidth(1f / count)
                        .fillMaxHeight()
                        .offset {
                            // 拖动中直接用手指位置（零延迟），松手后用弹簧动画的值
                            val pos = dragPos ?: indicator.value
                            IntOffset((pos * barWidthPx / count).roundToInt(), 0)
                        }
                        // 放在 clip 之前：整块圆角底连同裁剪一起缩放
                        .graphicsLayer { scaleX = indicatorScale; scaleY = indicatorScale }
                        .clip(RoundedCornerShape(percent = 50))
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        // 美术模块开启：选中底上再叠一层极淡的 energy 色，滑块像把底色「点亮」了一格
                        .then(
                            if (art.enabled && art.glow) {
                                Modifier.background(energy.primary.copy(alpha = 0.16f))
                            } else {
                                Modifier
                            }
                        )
                )
            }
            Row {
                items.forEachIndexed { index, (icon, label) ->
                    PillNavItem(
                        selected = activeIndex == index,
                        onClick = { onSelect(index) },
                        icon = icon,
                        label = label,
                        interactionSource = interactionSources[index],
                        dragging = dragging,
                        modifier = Modifier.width(NavItemWidth),
                    )
                }
            }
        }
    }
}

/** 胶囊里的一项：图标 + 文案上下排。选中态只改前景色，底色由整条共用的滑块负责。 */
@Composable
private fun PillNavItem(
    selected: Boolean,
    onClick: () -> Unit,
    icon: Painter,
    label: String,
    interactionSource: MutableInteractionSource,
    dragging: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val content by animateColorAsState(
        targetValue = if (selected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
        // 拖动中不做颜色过渡：滑块一离开就立刻恢复，否则会留下一段渐隐的拖影
        animationSpec = if (dragging) snap() else MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "nav-item-content",
    )
    // 按下时整体微微放大、松手弹回：走空间弹簧，回弹是弹簧自带的，不额外加关键帧。
    // 拖动中按「手指此刻在哪一格」决定放大谁：离开这一格立刻弹回，进入下一格由下一格接手。
    // 放大只跟手指位置走，不跟「按下了没有」走
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (if (dragging) selected else pressed) 1.12f else 1f,
        animationSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
        label = "nav-item-press",
    )
    Column(
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(percent = 50))
            // Role 与项目自己的 com.duallink.app.data.Role 重名，这里写全限定名
            .selectable(
                selected = selected,
                onClick = onClick,
                role = androidx.compose.ui.semantics.Role.Tab,
                interactionSource = interactionSource,
                // 不要水波纹：它跟「按下了没有」走，手指滑到别处后原格还亮着，
                // 正是要去掉的那层高亮。选中态与按下反馈由滑块和上面的缩放承担
                indication = null,
            )
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            painter = icon,
            contentDescription = null,
            modifier = Modifier.size(22.dp),
            tint = content,
        )
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = content)
    }
}

@Preview(name = "悬浮胶囊底栏 · 浅色", showBackground = true)
@Preview(name = "悬浮胶囊底栏 · 深色", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun FloatingPillNavBarPreview() {
    val tabState = remember { mutableStateOf(0) }
    DualLinkTheme(dynamicColor = false) {
        Box(Modifier.padding(12.dp)) {
            FloatingPillNavBar(selectedTabState = tabState, onSelect = { tabState.value = it })
        }
    }
}

/**
 * 日志页可见时把列表滚到最新一条。
 * 单独成一个小组件：读 [tabState] 的只有它和胶囊，页面本身不会跟着重组。
 */
@Composable
private fun LogAutoScroll(
    tabState: State<Int>,
    logs: List<String>,
    listState: LazyListState,
) {
    val tab = tabState.value
    LaunchedEffect(logs.size, tab) {
        if (tab == 1 && logs.isNotEmpty()) listState.animateScrollToItem(logs.size - 1)
    }
}

/**
 * 日志页：隐藏时喂给它一份冻结的快照。
 * 预渲染后日志页一直留在组合里，而日志是来得最勤的状态；直接喂活的 logs，
 * 每来一条都会在隐藏页上重组一次，撞上胶囊动画就是一个尖峰。
 * 冻结的快照保留了已组合的条目，切回日志页时只补上隐藏期间新增的那几条。
 */
@Composable
private fun GatedLogPane(
    tabState: State<Int>,
    logs: List<String>,
    listState: LazyListState,
    onRepair: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val visible = tabState.value == 1
    var frozen by remember { mutableStateOf(logs.toList()) }
    LaunchedEffect(visible) { frozen = logs.toList() }
    LogPane(
        logs = if (visible) logs else frozen,
        listState = listState,
        onRepair = onRepair,
        onClear = onClear,
        modifier = modifier,
    )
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

/**
 * 打开本应用的通知使用权设置。
 *
 * 优先走 Android 11+ 的通知使用权详情页并带上本机监听器组件名：ColorOS 17 实测落到
 * 「设备和应用通知 → DualLink」页（开关「授予通知权限」就在首屏），少翻一层列表；
 * 个别 ROM 不认详情页时退回标准的通知使用权列表页。打不开不崩，返回原因供日志记录。
 */
private fun openNotifListenerDetail(ctx: Context): String? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).apply {
            putExtra(
                Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                ComponentName(ctx, NotifListenerService::class.java).flattenToString(),
            )
        }
        if (runCatching { ctx.startActivity(detail) }.isSuccess) return null
    }
    return runCatching {
        ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }.exceptionOrNull()?.let { "无法打开通知使用权页面：${it.message}" }
}

/**
 * 项目仓库地址（源码与更新说明的固定入口，设置页「项目地址」卡片直接展示）。
 * 只读展示 / 外部浏览器打开，不涉及网络权限（App 本身不声明 INTERNET）。
 */
private const val PROJECT_URL = "https://github.com/MHANSERC/DualLink"

/** 打开项目主页：交给系统浏览器；没有可处理的应用时只落日志，不让界面崩。 */
private fun openProjectUrl(ctx: Context) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(PROJECT_URL))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val err = runCatching { ctx.startActivity(intent) }.exceptionOrNull()
    LinkHub.log(
        if (err == null) "已打开项目主页：$PROJECT_URL"
        else "打开项目主页失败：${err.javaClass.simpleName}: ${err.message}"
    )
}

/** 复制项目地址到剪贴板，方便发给自己或转给另一台手机。 */
private fun copyProjectUrl(ctx: Context) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    if (cm == null) {
        LinkHub.log("剪贴板不可用，无法复制项目地址")
    } else {
        cm.setPrimaryClip(ClipData.newPlainText("DualLink 项目地址", PROJECT_URL))
        LinkHub.log("项目地址已复制：$PROJECT_URL")
    }
}

/**
 * 设置页：保活、省电设置、兼容性自检三块从主页挪到这里。
 *
 * 这三块都是「装机时做一次、排查时才回头看」的低频内容，留在主页会挤掉连接与开关。
 * 上下顺序照旧：保活里那句「去下面的省电设置里点一下」仍然成立。
 */
@Composable
private fun SettingsPane(
    batteryOk: Boolean,
    overlayOk: Boolean,
    guide: RomGuide.Guide,
    homeOrder: List<HomeCard>,
    onHomeOrderChange: (List<HomeCard>) -> Unit,
) {
    val ctx = LocalContext.current
    // 桌面图标底色：本机偏好（不同步对端）。点击切换时由 LauncherIcon 启停 activity-alias，
    // 成功才更新这里与磁盘；失败给出提示并保持原值。
    var launcherLight by remember { mutableStateOf(ctx.launcherIconLight) }
    val pickLauncherIcon: (Boolean) -> Unit = { light ->
        if (light != launcherLight) {
            if (LauncherIcon.switchTo(ctx, light)) {
                launcherLight = light
                LinkHub.log("🎨 桌面图标已切换为${if (light) "白色底" else "深色底"}")
                Toast.makeText(
                    ctx.applicationContext,
                    "已切换，返回桌面查看新图标",
                    Toast.LENGTH_SHORT,
                ).show()
            } else {
                LinkHub.log("⚠️ 桌面图标切换失败（系统拒绝修改组件状态）")
                Toast.makeText(
                    ctx.applicationContext,
                    "切换失败，请稍后再试",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }
    // 后台隐藏：在「最近任务」隐藏卡片。开启前先弹确认（部分 ROM 要先给任务卡加锁后台），
    // 确认后才真正改任务属性并落盘；关闭立即生效。
    var hideRecents by remember { mutableStateOf(ctx.hideFromRecents) }
    var hideConfirmOpen by remember { mutableStateOf(false) }
    val applyHideRecents: (Boolean) -> Unit = { hidden ->
        val activity = ctx as? Activity
        val ok = activity != null && RecentsHide.setHidden(activity, hidden)
        if (ok) {
            ctx.hideFromRecents = hidden
            hideRecents = hidden
            LinkHub.log(
                if (hidden) "🙈 已开启后台隐藏：最近任务不再显示 DualLink 卡片"
                else "👁 已关闭后台隐藏：最近任务恢复显示 DualLink 卡片"
            )
        } else {
            LinkHub.log("⚠️ 后台隐藏设置失败（系统未接受任务属性）")
            Toast.makeText(ctx.applicationContext, "设置失败，请稍后再试", Toast.LENGTH_SHORT).show()
        }
    }
    if (hideConfirmOpen) {
        AlertDialog(
            onDismissRequest = { hideConfirmOpen = false },
            title = { Text("后台隐藏") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.gap)) {
                    Text("在「最近任务」隐藏卡片")
                    Text("隐藏卡片后可能导致部分设备无法给任务卡片加锁后台，建议先加锁后再隐藏，若已加锁或没有锁后台机制请继续")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    hideConfirmOpen = false
                    applyHideRecents(true)
                }) { Text("继续") }
            },
            dismissButton = {
                TextButton(onClick = { hideConfirmOpen = false }) { Text("取消") }
            },
        )
    }
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(
            start = Spacing.page,
            end = Spacing.page,
            top = Spacing.pageTop,
            bottom = FloatingNavClearance,
        ),
    ) {
        item {
            Text("设置", style = MaterialTheme.typography.titleLarge)
            Text(
                "主页编辑、保活、省电与兼容性自检",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        item {
            // ---------------- 项目地址（找更新用，放设置页最顶上）----------------
            Spacer(Modifier.height(Spacing.gap))
            SectionCard(
                title = "项目地址",
                subtitle = "源码与更新包都在这里",
                icon = painterResource(R.drawable.ic_link),
            ) {
                Text(
                    PROJECT_URL,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilledTonalButton(
                        onClick = { openProjectUrl(ctx) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_link),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("打开主页")
                    }
                    OutlinedButton(
                        onClick = { copyProjectUrl(ctx) },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_content_copy),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("复制链接")
                    }
                }
            }
        }
        item {
            // ---------------- 桌面图标（深色底 / 白色底，本机偏好）----------------
            Spacer(Modifier.height(Spacing.gap))
            SectionCard(
                title = "桌面图标",
                subtitle = "深色底 / 白色底，只影响本机桌面图标",
                icon = rememberVectorPainter(Icons.Filled.Home),
                trailing = { StatusTag(if (launcherLight) "白色底" else "深色底") },
            ) {
                Text(
                    "切换后返回桌面查看；部分桌面可能需要几秒才刷新图标，若没变可返回桌面再进一次。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (launcherLight) {
                        OutlinedButton(
                            onClick = { pickLauncherIcon(false) },
                            modifier = Modifier.weight(1f)
                        ) { Text("深色底") }
                        Button(
                            onClick = { pickLauncherIcon(true) },
                            modifier = Modifier.weight(1f)
                        ) { Text("白色底") }
                    } else {
                        Button(
                            onClick = { pickLauncherIcon(false) },
                            modifier = Modifier.weight(1f)
                        ) { Text("深色底") }
                        OutlinedButton(
                            onClick = { pickLauncherIcon(true) },
                            modifier = Modifier.weight(1f)
                        ) { Text("白色底") }
                    }
                }
            }
        }
        item {
            // ---------------- 后台隐藏（最近任务隐藏卡片）----------------
            Spacer(Modifier.height(Spacing.gap))
            SectionCard(
                title = "后台隐藏",
                subtitle = "在「最近任务」隐藏卡片",
                icon = rememberVectorPainter(Icons.Filled.Lock),
                trailing = {
                    StatusTag(
                        text = if (hideRecents) "已隐藏" else "显示中",
                        tone = if (hideRecents) TagTone.NEUTRAL else TagTone.POSITIVE,
                    )
                },
            ) {
                Text(
                    "只隐藏「最近任务」里的卡片，不影响前台服务、通知镜像与蓝牙连接。隐藏后可能无法给任务卡片加锁后台，若需要锁后台请先加锁再开启。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                SwitchRow("在「最近任务」隐藏卡片", hideRecents) { want ->
                    if (want) hideConfirmOpen = true else applyHideRecents(false)
                }
            }
        }
        item {
            // ---------------- 显示在其他应用上层（后台自动写剪贴板）----------------
            // ColorOS 17 等系统把后台写剪贴板做成 AppOps 前台门：未授权时「剪贴板同步」与
            // 「验证码复制」的后台自动写入/透明页补写都会被拦，只能弹通知等用户点一下；
            // 这里给一个常驻入口，随时查看授权状态并直达系统设置页（可选权限，不授权也能用）。
            Spacer(Modifier.height(Spacing.gap))
            SectionCard(
                title = "显示在其他应用上层",
                subtitle = "后台自动写入剪贴板（剪贴板同步 / 验证码复制）",
                icon = painterResource(R.drawable.ic_content_copy),
                trailing = {
                    StatusTag(
                        text = if (overlayOk) "已授权" else "未授权",
                        tone = if (overlayOk) TagTone.POSITIVE else TagTone.WARNING,
                    )
                },
            ) {
                Text(
                    "部分系统（ColorOS 17 等）会在后台拦截剪贴板写入：未授权时，收到对端剪贴板或镜像验证码只能弹通知等你点一下才写进去；授权后后台自动写入与回读校验才能直接生效。这是可选权限，不授权也能正常使用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (overlayOk) {
                    Text(
                        "已授权，后台自动写入可直接生效。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                } else {
                    Button(
                        onClick = {
                            if (!OverlayAccess.openSettings(ctx)) {
                                LinkHub.log("无法打开「显示在其他应用上层」设置页")
                                Toast.makeText(
                                    ctx.applicationContext,
                                    "打不开系统设置页，请手动前往：应用信息 → 显示在其他应用上层",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("去开启「显示在其他应用上层」")
                    }
                }
                if (OverlayAccess.isMiuiFamily()) {
                    Text(
                        "小米 / Redmi / POCO 还需要在同一权限页把「后台弹出界面」设为允许，后台拉起透明页补写才不会被拦。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = {
                            runCatching { ctx.startActivity(OverlayAccess.backgroundStartIntent(ctx)) }
                                .onFailure { LinkHub.log("无法打开小米权限编辑页：${it.message}") }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("打开小米权限编辑页（后台弹出界面）")
                    }
                }
            }
        }
        item {
            // ---------------- 主页编辑 ----------------
            // 只存本机偏好、不同步对端；改动立即回调给 MirrorScreen 落盘并让主页按新顺序重组
            Spacer(Modifier.height(Spacing.gap))
            HomeOrderEditorCard(
                order = homeOrder,
                onOrderChange = onHomeOrderChange,
            )
        }
        item {
            // ---------------- 保活（方案 §7.1 三路）----------------
            Spacer(Modifier.height(Spacing.gap))
            SectionCard(
                title = "保活",
                icon = painterResource(R.drawable.ic_shield),
                trailing = { StatusTag("前台服务运行中") },
            ) {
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
                Text(
                    // 注意括号：`"a" + if (c) "x" else "y" + "z"` 会把 "z" 只接到 else 分支上
                    // R5：上次对端是完整蓝牙 MAC，属硬件身份，这里只留 OUI 段
                    "自动重连：" + (if (ctx.autoConnect) "开" else "关") +
                        "｜上次对端 " + ctx.lastPeerMac.let {
                            if (it.isEmpty()) "—" else LinkHub.maskedMac(it)
                        },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        item {
            // ---------------- 省电引导（方案 §7.2 第④层）----------------
            Spacer(Modifier.height(Spacing.gap))
            SectionCard(
                title = "省电设置（${guide.rom.label}）",
                icon = painterResource(R.drawable.ic_battery),
                trailing = {
                    StatusTag(
                        text = if (batteryOk) "已豁免" else "未豁免",
                        tone = if (batteryOk) TagTone.POSITIVE else TagTone.ERROR,
                    )
                },
            ) {
                Text(
                    "系统会冻结后台 App。不做这几步，熄屏久了收不到通知。",
                    style = MaterialTheme.typography.bodySmall,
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
        item {
            // ---------------- 兼容性自检（分发测试用）----------------
            Spacer(Modifier.height(Spacing.gap))
            SectionCard(
                title = "兼容性自检（${guide.rom.short}）",
                icon = rememberVectorPainter(Icons.Filled.Info),
                trailing = {
                    Text(
                        CompatReport.modelLine(),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
            ) {
                Text(
                    "识别依据：" + guide.evidence,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "App " + CompatReport.appVersion(ctx),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    "分发测试时让对方点「复制报告」，把整段文本发回即可定位问题。",
                    style = MaterialTheme.typography.bodySmall,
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
    }
}

@Preview(name = "设置页 · 浅色", showBackground = true, widthDp = 360, heightDp = 800)
@Preview(
    name = "设置页 · 深色",
    showBackground = true,
    widthDp = 360,
    heightDp = 800,
    uiMode = Configuration.UI_MODE_NIGHT_YES
)
@Composable
private fun SettingsPanePreview() {
    DualLinkTheme(dynamicColor = false) {
        SettingsPane(
            batteryOk = true,
            overlayOk = false,
            guide = RomGuide.Guide(
                rom = RomGuide.Rom.HYPER_OS,
                steps = listOf("示例省电步骤一", "示例省电步骤二"),
                intents = emptyList(),
                evidence = "示例机型",
            ),
            homeOrder = HomeLayout.defaultOrder,
            onHomeOrderChange = {},
        )
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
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
 * - 正常 → 「歌名 — 歌手」
 *
 * 不再在行首加 ▶ / ⏸ 符号（系统 emoji 在部分 ROM 上会渲染成橙色方块图标，用户要求去掉）。
 * 播放/暂停状态已由上方的「对端正在播放 / 对端已暂停」与中间按钮表达。
 */
private fun mediaLine(s: MediaState): String = when {
    !s.hasSession -> "没有正在播放的音乐"
    s.title.isEmpty() -> s.app.ifEmpty { "未知应用" }
    else -> s.title + (if (s.artist.isNotEmpty()) " — ${s.artist}" else "")
}

/**
 * 媒体卡片的小标题：**必须跟着对端真实状态走**。
 *
 * v1.1-beta7 之前这里写死「对端正在播放」，对端暂停、甚至根本没有播放会话时仍显示"正在播放"，
 * 与下一行由 [mediaLine] 给出的歌名 / 无会话文案自相矛盾。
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

/**
 * 「本机允许被对端唤醒的音乐软件」多选弹窗（2026-12-27）。
 *
 * 列出本机可启动应用（带搜索），整行点击切换勾选；改动即时保存并经 `/media/wake` 同步给对端。
 * 最多选 [MEDIA_WAKE_MAX_APPS] 个（选满后再点未选项只提示、不加入）。这里勾的是「对端可以拉起
 * 本机哪些应用」——对端按包名请求，本机只放行本列表里的包，对端不能借这个帧启动任意应用。
 */
@Composable
private fun MediaWakePickerDialog(
    apps: List<AppEntry>,
    selected: List<MediaWakeApp>,
    onToggle: (AppEntry) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var limitHit by remember { mutableStateOf(false) }
    val keyword = query.trim()
    val selectedPkgs = remember(selected) { selected.map { it.pkg }.toSet() }
    val visible = remember(keyword, apps) {
        if (keyword.isEmpty()) apps
        else apps.filter {
            it.label.contains(keyword, ignoreCase = true) ||
                it.pkg.contains(keyword, ignoreCase = true)
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("本机允许被对端唤醒的软件") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "勾选对端可以在本机拉起的音乐软件（已选 ${selected.size}/$MEDIA_WAKE_MAX_APPS）；" +
                        "改动立即同步，对端只能唤醒这里勾选的应用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    label = { Text("搜索应用名或包名") },
                    modifier = Modifier.fillMaxWidth()
                )
                if (limitHit) {
                    Text(
                        "最多选 $MEDIA_WAKE_MAX_APPS 个，先取消一个再选",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (visible.isEmpty()) {
                    Text(
                        "没有匹配的应用",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    LazyColumn(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                    ) {
                        items(visible, key = { it.pkg }) { app ->
                            val checked = app.pkg in selectedPkgs
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (!checked && selected.size >= MEDIA_WAKE_MAX_APPS) {
                                            limitHit = true
                                        } else {
                                            limitHit = false
                                            onToggle(app)
                                        }
                                    }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked = checked, onCheckedChange = null)
                                Column(
                                    Modifier
                                        .weight(1f)
                                        .padding(start = 8.dp)
                                ) {
                                    Text(app.label, style = MaterialTheme.typography.bodyMedium)
                                    Text(
                                        app.pkg,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("完成") }
        },
    )
}

@Preview(name = "唤醒应用选择 · 浅色", showBackground = true, widthDp = 360, heightDp = 640)
@Preview(
    name = "唤醒应用选择 · 深色",
    showBackground = true,
    widthDp = 360,
    heightDp = 640,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun MediaWakePickerPreview() {
    DualLinkTheme(dynamicColor = false) {
        MediaWakePickerDialog(
            apps = listOf(
                AppEntry("com.netease.cloudmusic", "网易云音乐"),
                AppEntry("com.tencent.qqmusic", "QQ音乐"),
                AppEntry("com.kugou.android", "酷狗音乐"),
            ),
            selected = listOf(
                MediaWakeApp("com.netease.cloudmusic", "网易云音乐"),
                MediaWakeApp("com.tencent.qqmusic", "QQ音乐"),
            ),
            onToggle = {},
            onDismiss = {},
        )
    }
}
