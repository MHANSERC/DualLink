package com.duallink.app.ui

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role as SemanticsRole
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.duallink.app.R
import com.duallink.app.link.LinkHub
import com.duallink.app.link.LinkService
import com.duallink.app.link.LinkState
import com.duallink.app.m0.hasBtPermissions
import com.duallink.app.m0.requiredBtPermissions
import com.duallink.app.m0.safeName
import com.duallink.app.model.Role
import com.duallink.app.model.switchesToPreset
import com.duallink.app.prefs.Prefs
import com.duallink.app.prefs.Prefs.directionOverridden
import com.duallink.app.prefs.Prefs.mirrorPreset
import com.duallink.app.prefs.Prefs.primaryToSecondary
import com.duallink.app.prefs.Prefs.role
import com.duallink.app.prefs.Prefs.secondaryToPrimary
import com.duallink.app.rom.NearbyPermGuide
import com.duallink.app.rom.OverlayAccess
import com.duallink.app.rom.RomGuide
import com.duallink.app.ui.components.ConnectionActionRow
import com.duallink.app.ui.components.SectionCard
import com.duallink.app.ui.components.StatusTag
import com.duallink.app.ui.components.TagTone
import com.duallink.app.ui.theme.DualLinkTheme
import com.duallink.app.ui.theme.Spacing
import kotlinx.coroutines.delay

// ---------------------------------------------------------------- 引导流程（纯逻辑，可单测）

/**
 * 首次引导的六个步骤，声明顺序就是执行顺序。
 *
 * 对应方案 §6.4「首次引导向导」：① 角色选择 ② 蓝牙权限 ③ 配对 ④ 通知访问权
 * ⑤ 后台可见（可选） ⑥ 电池设置。
 * 原方案第 ③ 步的 CDM 关联已随 CDM 整体移除（2026-12-11，对手机↔手机无保活收益），
 * 这一步改为「系统蓝牙配对 + 可选直连」。
 *
 * 第 ⑤ 步「后台可见」（显示在其他应用上层）是 2026-12-26 补的可选步骤：
 * ColorOS 17 等系统把后台写剪贴板做成 AppOps 前台门，不授权时「剪贴板同步」与
 * 「验证码复制」的后台自动写入都会被拦下、只能弹通知等用户点一下；这一步给出说明与
 * 一键跳转，但不作为强制步骤（可随时跳过，不阻塞完成，重入引导也不把它当起点）。
 */
internal enum class OnboardingStep(val title: String) {
    ROLE("选择角色"),
    BLUETOOTH("蓝牙权限"),
    PAIR("配对与连接"),
    NOTIFICATION("通知使用权"),
    OVERLAY("后台可见"),
    BATTERY("电池与后台"),
}

/**
 * 各步完成判据需要的状态快照（全部来自本机实时状态，不落盘）。
 *
 * [pairedCount] 与 [connected] 是 OR 关系：已经连上了必然已配对，任一成立即算「配对」完成。
 */
internal data class OnboardingStatus(
    val btGranted: Boolean = false,
    val pairedCount: Int = 0,
    val connected: Boolean = false,
    val notifAccess: Boolean = false,
    val postNotifOk: Boolean = false,
    /** 「显示在其他应用上层」是否已授权（可选步骤，不阻塞引导）。 */
    val overlayGranted: Boolean = false,
    val batteryIgnored: Boolean = false,
)

/**
 * 引导流程的纯逻辑：步骤顺序、进度、完成判据、重入时的起始步骤、返回后自动前进。
 *
 * 从 Composable 里抽出来的原因：这些判据全是纯函数，放 JVM 单测里可以把
 * 首步/末步、未配对、只给了一半权限、负值计数等边界直接钉死，不用靠真机点。
 */
internal object OnboardingFlow {

    val steps: List<OnboardingStep> = OnboardingStep.entries

    fun total(): Int = steps.size

    /** 第几步（从 1 起），用于「第 2 步 / 共 5 步」。 */
    fun stepNumber(step: OnboardingStep): Int = step.ordinal + 1

    /** 当前步骤的进度 0f..1f（含当前步）。 */
    fun progress(step: OnboardingStep): Float = (step.ordinal + 1).toFloat() / steps.size

    fun next(step: OnboardingStep): OnboardingStep? = steps.getOrNull(step.ordinal + 1)

    fun previous(step: OnboardingStep): OnboardingStep? = steps.getOrNull(step.ordinal - 1)

    fun isLast(step: OnboardingStep): Boolean = step == steps.last()

    /**
     * 这一步「做完了没有」。只用于状态展示与自动前进判据，不阻止用户点「下一步」：
     * 配对、电池优化都可能因为系统差异暂时做不成，不能把用户卡死在引导里。
     */
    fun isSatisfied(step: OnboardingStep, status: OnboardingStatus): Boolean = when (step) {
        // 角色始终有默认值（主力机），用户不改也算选过
        OnboardingStep.ROLE -> true
        OnboardingStep.BLUETOOTH -> status.btGranted
        OnboardingStep.PAIR -> status.connected || status.pairedCount > 0
        // 通知使用权与通知发送权限都在这一步里，两样都给才算完成
        OnboardingStep.NOTIFICATION -> status.notifAccess && status.postNotifOk
        // 「后台可见」是可选项：只用于状态展示与返回后自动继续，不阻塞引导
        OnboardingStep.OVERLAY -> status.overlayGranted
        OnboardingStep.BATTERY -> status.batteryIgnored
    }

    /**
     * 重入引导（从主页「打开权限引导」进来）时的起始步骤：
     * 直接落在第一个还没搞定的权限/设置步骤上，不用从角色重新翻一遍。
     * 配对与「后台可见」都是可选项，不作为起点判据；全部满足时回到第一步。
     */
    fun initialStep(firstRun: Boolean, status: OnboardingStatus): OnboardingStep {
        if (firstRun) return OnboardingStep.ROLE
        return when {
            !status.btGranted -> OnboardingStep.BLUETOOTH
            !status.notifAccess || !status.postNotifOk -> OnboardingStep.NOTIFICATION
            !status.batteryIgnored -> OnboardingStep.BATTERY
            else -> OnboardingStep.ROLE
        }
    }

    /**
     * 从系统设置返回后是否应当自动进入下一步。
     *
     * 只对「通知使用权」与「后台可见」这两步生效：这两步都要跳到系统设置页手动授权，
     * 流程是「检测未授权 → 说明用途 → 一键跳转 → 返回后自动检测并继续」。
     * 没点过跳转（[pendingReturn] 为 false）或条件仍未满足时一律不前进，避免抢走用户的操作。
     */
    fun shouldAutoAdvance(
        step: OnboardingStep,
        pendingReturn: Boolean,
        status: OnboardingStatus,
    ): Boolean = pendingReturn && (step == OnboardingStep.NOTIFICATION || step == OnboardingStep.OVERLAY) &&
        !isLast(step) && isSatisfied(step, status)
}

// ---------------------------------------------------------------- 引导主界面

/**
 * 首次引导向导（#27 首次引导合一）：把原来散在「开始界面 / 主页授权卡 / 设置页省电设置」
 * 里的几件事串成一条链 —— 角色 → 蓝牙权限 → 配对与连接 → 通知使用权 → 后台可见 → 电池与后台。
 *
 * 入口有两个：
 * - 首次安装：MainActivity 在 startPermissionDone=false 时直接进本页（[firstRun] = true）；
 * - 主页「打开权限引导」：作为二级页盖在主页上重入（[firstRun] = false），右上角可关闭，
 *   且直接从第一个未完成的步骤开始（见 [OnboardingFlow.initialStep]）。
 *
 * 每一步都可以「稍后设置」跳过（首启）或点「下一步」跳过：引导是加速器，不是闸门。
 * 所有状态都实时读取系统/Preference，回到前台（ON_RESUME）自动刷新；
 * 通知使用权这一步点过跳转后，返回时检测到权限已给会自动进入下一步。
 */
@Composable
fun OnboardingScreen(firstRun: Boolean, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val activity = remember(ctx) { ctx.findActivity() }
    // Activity 本身不实现 LifecycleOwner，只有 ComponentActivity 才是
    val lifecycleOwner = remember(ctx) { ctx.findActivity() as? LifecycleOwner }
    val guide = remember { RomGuide.detect(ctx) }
    val adapter = remember { ctx.getSystemService(BluetoothManager::class.java)?.adapter }

    // ---------------- 各步骤状态 ----------------
    var role by remember { mutableStateOf(ctx.role) }
    var scanOk by remember { mutableStateOf(isPermGranted(ctx, Manifest.permission.BLUETOOTH_SCAN)) }
    var connectOk by remember { mutableStateOf(isPermGranted(ctx, Manifest.permission.BLUETOOTH_CONNECT)) }
    // 是否已经发起过一次系统弹窗；用于区分「还没问过」和「问了被永久拒绝」
    var asked by rememberSaveable { mutableStateOf(false) }
    // 从系统设置页返回时 shouldShowRequestPermissionRationale 不会触发重组，靠它手动踢一脚
    var tick by remember { mutableIntStateOf(0) }
    var btOpenError by remember { mutableStateOf("") }

    var btDevices by remember { mutableStateOf(emptyList<BluetoothDevice>()) }
    var selectedAddress by remember { mutableStateOf<String?>(null) }
    var linkState by remember { mutableStateOf(LinkHub.state) }

    var notifAccess by remember { mutableStateOf(Prefs.isNotificationAccessGranted(ctx)) }
    var postNotifOk by remember { mutableStateOf(postNotificationsGranted(ctx)) }
    // 用户点了「开启通知使用权」后置 true：回到前台一旦检测到权限已给，就自动进入下一步
    var pendingReturn by rememberSaveable { mutableStateOf(false) }
    var notifOpenError by remember { mutableStateOf("") }

    var overlayOk by remember { mutableStateOf(OverlayAccess.isGranted(ctx)) }
    // 用户点了「去开启后台可见」后置 true：回到前台一旦检测到已授权就自动进入下一步
    var overlayPendingReturn by rememberSaveable { mutableStateOf(false) }
    var overlayOpenError by remember { mutableStateOf("") }

    var batteryOk by remember { mutableStateOf(RomGuide.isBatteryOptimizationIgnored(ctx)) }
    var batteryOpenError by remember { mutableStateOf("") }
    // 每次 ON_RESUME 自增：只用来告诉组合「刚从系统页回来」，不参与任何业务判据
    var resumedTick by remember { mutableIntStateOf(0) }

    // 初始步骤：首启从角色开始；重入直接落到第一个未完成的权限步骤
    val initialStatus = OnboardingStatus(
        btGranted = hasBtPermissions(ctx),
        notifAccess = Prefs.isNotificationAccessGranted(ctx),
        postNotifOk = postNotificationsGranted(ctx),
        overlayGranted = OverlayAccess.isGranted(ctx),
        batteryIgnored = RomGuide.isBatteryOptimizationIgnored(ctx),
    )
    var stepIndex by rememberSaveable {
        mutableStateOf(OnboardingFlow.initialStep(firstRun, initialStatus).ordinal)
    }
    val step = OnboardingStep.entries[stepIndex]

    val status = OnboardingStatus(
        btGranted = scanOk && connectOk,
        pairedCount = btDevices.size,
        connected = linkState == LinkState.CONNECTED,
        notifAccess = notifAccess,
        postNotifOk = postNotifOk,
        overlayGranted = overlayOk,
        batteryIgnored = batteryOk,
    )

    val refresh: () -> Unit = {
        scanOk = isPermGranted(ctx, Manifest.permission.BLUETOOTH_SCAN)
        connectOk = isPermGranted(ctx, Manifest.permission.BLUETOOTH_CONNECT)
        btDevices = if (scanOk && connectOk) bondedDevices(adapter) else emptyList()
        if (selectedAddress == null || btDevices.none { it.address == selectedAddress }) {
            selectedAddress = btDevices.firstOrNull()?.address
        }
        linkState = LinkHub.state
        notifAccess = Prefs.isNotificationAccessGranted(ctx)
        postNotifOk = postNotificationsGranted(ctx)
        overlayOk = OverlayAccess.isGranted(ctx)
        batteryOk = RomGuide.isBatteryOptimizationIgnored(ctx)
        tick++
    }

    // 回到前台就刷新全部状态：用户可能刚从系统设置 / 授权框里回来
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refresh()
                resumedTick++
            }
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose { lifecycleOwner?.lifecycle?.removeObserver(observer) }
    }

    // 链路状态是异步变化的，配对也可能刚在系统蓝牙设置里完成：这两样每秒跟一次
    LaunchedEffect(Unit) {
        while (true) {
            linkState = LinkHub.state
            if (scanOk && connectOk) {
                val list = bondedDevices(adapter)
                if (list.map { it.address } != btDevices.map { it.address }) btDevices = list
                if (selectedAddress == null || list.none { it.address == selectedAddress }) {
                    selectedAddress = list.firstOrNull()?.address
                }
            }
            delay(1000)
        }
    }

    // 返回后自动检测并继续：只在通知使用权这一步、且确实点过跳转时生效
    LaunchedEffect(stepIndex, pendingReturn, notifAccess, postNotifOk) {
        if (OnboardingFlow.shouldAutoAdvance(step, pendingReturn, status)) {
            pendingReturn = false
            OnboardingFlow.next(step)?.let { stepIndex = it.ordinal }
        }
    }

    // 「后台可见」同理：点过「去开启」并返回后发现已授权，自动进入下一步
    LaunchedEffect(stepIndex, overlayPendingReturn, overlayOk) {
        if (OnboardingFlow.shouldAutoAdvance(step, overlayPendingReturn, status)) {
            overlayPendingReturn = false
            OnboardingFlow.next(step)?.let { stepIndex = it.ordinal }
        }
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        asked = true
        refresh()
    }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        refresh()
    }

    val allBtOk = scanOk && connectOk
    val supportsNearbyPerm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    // 永久拒绝：弹过、没给、系统也不再弹说明框（两个权限要一起判断，只废一个也算废）
    val permanentlyDenied = remember(allBtOk, asked, tick, activity) {
        supportsNearbyPerm && !allBtOk && asked && activity != null &&
            !activity.shouldShowRequestPermissionRationale(Manifest.permission.BLUETOOTH_SCAN) &&
            !activity.shouldShowRequestPermissionRationale(Manifest.permission.BLUETOOTH_CONNECT)
    }

    // 选角色：首启只写角色（方向保持默认「主力→备用」，对两种角色都正确）；
    // 重入引导时用户可能已有方向配置，与主页「本机角色」同口径：翻转两个单方向开关
    // 保持实际通知流向不变，并把新配置推给对端。
    val onSelectRole: (Role) -> Unit = { picked ->
        if (role != picked) {
            val old = role
            role = picked
            ctx.role = picked
            if (!firstRun) {
                val oldP2s = ctx.primaryToSecondary
                val oldS2p = ctx.secondaryToPrimary
                ctx.primaryToSecondary = oldS2p
                ctx.secondaryToPrimary = oldP2s
                ctx.directionOverridden = true
                ctx.mirrorPreset = switchesToPreset(ctx.primaryToSecondary, ctx.secondaryToPrimary)
                LinkHub.pushDirectionConfig(ctx)
            }
            LinkHub.log("引导：本机角色设为 ${picked.label}（原 ${old.label}）")
        }
    }

    val prevStep = OnboardingFlow.previous(step)
    val onPrev: (() -> Unit)? = if (prevStep != null) {
        {
            pendingReturn = false
            overlayPendingReturn = false
            stepIndex = prevStep.ordinal
        }
    } else null

    // 系统返回手势：不在第一步时回到上一步；在第一步时交还给外层（重入时收起二级页）
    BackHandler(enabled = prevStep != null) {
        pendingReturn = false
        overlayPendingReturn = false
        stepIndex = prevStep!!.ordinal
    }

    OnboardingShell(
        step = step,
        firstRun = firstRun,
        onClose = onDone,
        onPrev = onPrev,
        onNext = {
            pendingReturn = false
            overlayPendingReturn = false
            val next = OnboardingFlow.next(step)
            if (next == null) onDone() else stepIndex = next.ordinal
        },
        nextLabel = if (OnboardingFlow.isLast(step)) "完成" else "下一步",
        showSkip = firstRun,
        onSkip = onDone,
    ) { current ->
        when (current) {
            OnboardingStep.ROLE -> RoleStep(role = role, onSelect = onSelectRole)

            OnboardingStep.BLUETOOTH -> BluetoothStep(
                guide = guide,
                scanOk = scanOk,
                connectOk = connectOk,
                supportsNearbyPerm = supportsNearbyPerm,
                permanentlyDenied = permanentlyDenied,
                openError = btOpenError,
                onRequest = { permLauncher.launch(requiredBtPermissions()) },
                onOpenSettings = {
                    btOpenError = NearbyPermGuide.openNearbyPermSettings(ctx, guide.rom) ?: ""
                },
            )

            OnboardingStep.PAIR -> PairStep(
                btGranted = allBtOk,
                devices = btDevices.map { OnboardingDevice(it.safeName(), it.address) },
                selectedAddress = selectedAddress,
                linkState = linkState,
                onSelect = { selectedAddress = it.address },
                onOpenBluetoothSettings = {
                    runCatching { ctx.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
                        .onFailure { LinkHub.log("无法打开蓝牙设置页：${it.message}") }
                },
                onListen = { LinkService.listen(ctx) },
                onConnect = {
                    val target = btDevices.firstOrNull { it.address == selectedAddress }
                    if (target == null) {
                        LinkHub.log(
                            if (btDevices.isEmpty()) "没有已配对设备，请先在系统蓝牙里配对"
                            else "请先在上方列表里选择要连接的对端设备"
                        )
                    } else {
                        LinkService.connect(ctx, target)
                    }
                },
                onDisconnect = { LinkService.disconnect(ctx) },
            )

            OnboardingStep.NOTIFICATION -> NotificationStep(
                notifAccess = notifAccess,
                postNotifOk = postNotifOk,
                openError = notifOpenError,
                onOpenAccessSettings = {
                    runCatching {
                        ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    }.onSuccess {
                        pendingReturn = true
                        notifOpenError = ""
                    }.onFailure {
                        notifOpenError = "无法打开通知使用权页面：${it.message}"
                        LinkHub.log(notifOpenError)
                    }
                },
                onOpenAppDetails = {
                    runCatching {
                        ctx.startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:${ctx.packageName}"),
                            )
                        )
                    }.onFailure { LinkHub.log("无法打开应用详情页：${it.message}") }
                },
                onRequestPostNotif = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                },
            )

            OnboardingStep.OVERLAY -> OverlayStep(
                overlayOk = overlayOk,
                isMiui = OverlayAccess.isMiuiFamily(),
                openError = overlayOpenError,
                onOpenOverlaySettings = {
                    if (OverlayAccess.openSettings(ctx)) {
                        overlayPendingReturn = true
                        overlayOpenError = ""
                    } else {
                        overlayOpenError = "无法打开「显示在其他应用上层」设置页"
                        LinkHub.log(overlayOpenError)
                    }
                },
                onOpenBackgroundStart = {
                    runCatching { ctx.startActivity(OverlayAccess.backgroundStartIntent(ctx)) }
                        .onFailure {
                            overlayOpenError = "无法打开小米权限编辑页：${it.message}"
                            LinkHub.log(overlayOpenError)
                        }
                },
            )

            OnboardingStep.BATTERY -> BatteryStep(
                guide = guide,
                batteryOk = batteryOk,
                openError = batteryOpenError,
                onRequestIgnore = {
                    runCatching {
                        ctx.startActivity(RomGuide.requestIgnoreBatteryOptimization(ctx))
                    }.onFailure {
                        batteryOpenError = "无法打开电池优化设置：${it.message}"
                        LinkHub.log(batteryOpenError)
                    }
                },
                onOpenBackground = {
                    val err = RomGuide.openBestSettings(ctx, guide)
                    batteryOpenError = err ?: ""
                    if (err != null) LinkHub.log(err)
                },
            )
        }
    }
}

// ---------------------------------------------------------------- 引导外框（无状态，可预览）

/**
 * 引导页的固定骨架：标题 + 步骤进度 + 内容区（weight 1f，由各步自己滚动）+ 底部按钮。
 * 无状态，所有数据与回调由 [OnboardingScreen] 注入，方便 @Preview 与测试。
 */
@Composable
private fun OnboardingShell(
    step: OnboardingStep,
    firstRun: Boolean,
    onClose: () -> Unit,
    onPrev: (() -> Unit)?,
    onNext: () -> Unit,
    nextLabel: String,
    showSkip: Boolean,
    onSkip: () -> Unit,
    content: @Composable (OnboardingStep) -> Unit,
) {
    // transitionSpec 不是 @Composable 作用域，spec 先在组合里取出来
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = Spacing.page)
            .padding(top = Spacing.pageTop, bottom = Spacing.pageBottom),
        verticalArrangement = Arrangement.spacedBy(Spacing.gap),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (firstRun) "开始使用 DualLink" else "设置引导",
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    "第 ${OnboardingFlow.stepNumber(step)} 步 / 共 ${OnboardingFlow.total()} 步 · ${step.title}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // 重入引导是盖在主页上的二级页：右上角给一个明确的关闭入口
            if (!firstRun) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Filled.Close, contentDescription = "关闭")
                }
            }
        }

        StepProgressBar(current = step)

        AnimatedContent(
            targetState = step,
            transitionSpec = {
                fadeIn(animationSpec = effects) togetherWith fadeOut(animationSpec = effects)
            },
            label = "onboarding-step",
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) { current ->
            Box(Modifier.fillMaxSize()) {
                content(current)
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.inner),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onPrev != null) {
                OutlinedButton(onClick = onPrev, modifier = Modifier.weight(1f)) {
                    Text("上一步")
                }
            }
            Button(onClick = onNext, modifier = Modifier.weight(1f)) {
                Text(nextLabel)
                if (!OnboardingFlow.isLast(step)) {
                    Spacer(Modifier.width(Spacing.iconText))
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        if (showSkip) {
            // 「稍后」是全页最轻的层级，用 TextButton
            TextButton(onClick = onSkip, modifier = Modifier.fillMaxWidth()) {
                Text("稍后设置")
            }
        }
    }
}

/** 分段进度条：已走过与当前步骤点亮，未到的保持底色。 */
@Composable
private fun StepProgressBar(current: OnboardingStep, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Row(modifier = modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        OnboardingStep.entries.forEach { s ->
            val color = when {
                s == current -> scheme.primary
                s.ordinal < current.ordinal -> scheme.primary.copy(alpha = 0.45f)
                else -> scheme.surfaceContainerHighest
            }
            Box(
                Modifier
                    .weight(1f)
                    .height(6.dp)
                    .clip(RoundedCornerShape(percent = 50))
                    .background(color)
            )
        }
    }
}

// ---------------------------------------------------------------- 第 1 步：角色选择

@Composable
private fun RoleStep(role: Role, onSelect: (Role) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Spacing.gap),
    ) {
        Text("这台手机在双机配合里扮演什么角色？", style = MaterialTheme.typography.titleMedium)
        Text(
            "之后可以在主页「本机角色」里随时修改。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.gap),
        ) {
            RoleOptionCard(
                role = Role.PRIMARY,
                selected = role == Role.PRIMARY,
                onClick = { onSelect(Role.PRIMARY) },
                modifier = Modifier.weight(1f),
            )
            RoleOptionCard(
                role = Role.SECONDARY,
                selected = role == Role.SECONDARY,
                onClick = { onSelect(Role.SECONDARY) },
                modifier = Modifier.weight(1f),
            )
        }
        SectionCard(
            title = "通知怎么走",
            icon = rememberVectorPainter(Icons.Filled.Info),
        ) {
            Text(
                when (role) {
                    Role.PRIMARY -> "默认：本机（主力机）的通知 → 备用机"
                    Role.SECONDARY -> "默认：主力机的通知 → 本机（备用机）"
                },
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "连接后两端会自动同步角色与方向；也可以在主页「通知镜像」里改成双向或自定义。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 两张对比卡之一：整卡可点，选中态用主色描边 + 勾标记，不靠颜色单独传达。 */
@Composable
private fun RoleOptionCard(
    role: Role,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val title: String
    val desc: String
    val icon: Painter
    when (role) {
        Role.PRIMARY -> {
            title = "主力机"
            desc = "日常在用的手机\n通知同步给备用机"
            icon = rememberVectorPainter(Icons.Filled.Phone)
        }
        Role.SECONDARY -> {
            title = "备用机"
            desc = "手边或包里的第二台\n接收主力机的通知"
            icon = rememberVectorPainter(Icons.Filled.Notifications)
        }
    }
    Card(
        modifier = modifier.selectable(
            selected = selected,
            onClick = onClick,
            role = SemanticsRole.RadioButton,
        ),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = if (selected) scheme.secondaryContainer else scheme.surfaceContainerLow,
        ),
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) scheme.primary else scheme.outlineVariant,
        ),
    ) {
        Column(
            modifier = Modifier.padding(Spacing.card),
            verticalArrangement = Arrangement.spacedBy(Spacing.inner),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    painter = icon,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                    tint = if (selected) scheme.primary else scheme.onSurfaceVariant,
                )
                if (selected) {
                    Icon(
                        Icons.Filled.CheckCircle,
                        contentDescription = "已选",
                        tint = scheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                desc,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant,
            )
        }
    }
}

// ---------------------------------------------------------------- 第 2 步：蓝牙权限

/**
 * 蓝牙权限步骤：沿用原 StartPermissionScreen 的全部逻辑与文案（v1.1-beta3）。
 *
 * 为什么单独做这一步：Android 12+ 的 BLUETOOTH_SCAN / BLUETOOTH_CONNECT 是运行时权限，
 * 国产 ROM 又普遍把它摆在「权限 → 附近的设备」这种二级深处，用户在主页看到「扫描不到
 * 设备」时根本不知道该去哪开。把这一步前置，并在永久拒绝后给出该 ROM 的精确路径。
 *
 * 权限数组与判定**复用** m0/RfcommM0.kt 的 requiredBtPermissions() / hasBtPermissions()，
 * 本文件不另写一份，避免两处权限清单漂移。
 */
@Composable
private fun BluetoothStep(
    guide: RomGuide.Guide,
    scanOk: Boolean,
    connectOk: Boolean,
    supportsNearbyPerm: Boolean,
    permanentlyDenied: Boolean,
    openError: String,
    onRequest: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val allOk = scanOk && connectOk
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Spacing.gap),
    ) {
        Text(
            "DualLink 通过蓝牙直连另一台手机，需要「附近的设备」权限；本应用不读取你的位置信息。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // ---------------- 本机识别 + 该 ROM 的权限位置 ----------------
        SectionCard(
            title = "本机系统：${guide.rom.label}",
            icon = rememberVectorPainter(Icons.Filled.Info),
        ) {
            Text(
                "权限位置：${NearbyPermGuide.path(guide.rom)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        // ---------------- 权限状态与操作区 ----------------
        SectionCard(
            title = "权限状态",
            icon = rememberVectorPainter(Icons.Filled.Lock),
            trailing = {
                StatusTag(
                    text = if (allOk) "已授权" else "未授权",
                    tone = if (allOk) TagTone.POSITIVE else TagTone.ERROR,
                )
            },
        ) {
            PermissionStateRow("附近设备（蓝牙扫描）", scanOk)
            PermissionStateRow("蓝牙连接", connectOk)

            when {
                !supportsNearbyPerm -> Text(
                    "当前系统没有『附近的设备』权限，直接使用已配对设备",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                allOk -> Text(
                    "已授权，点「下一步」继续。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )

                !permanentlyDenied -> Button(
                    onClick = onRequest,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(Spacing.iconText))
                    Text("允许查找附近的设备")
                }

                else -> {
                    Text(
                        "系统已不再弹窗，请到设置里手动开启",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    Button(
                        onClick = onOpenSettings,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(Spacing.iconText))
                        Text("去系统设置开启")
                    }
                }
            }

            if (openError.isNotEmpty()) {
                Text(
                    openError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        if (!supportsNearbyPerm) {
            Text(
                "Android 12 以下没有这项权限，直接用已配对的设备即可。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PermissionStateRow(name: String, granted: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(name, style = MaterialTheme.typography.bodyMedium)
        // 状态统一走 StatusTag，不再是「彩色图标 + 彩色小字」两处颜色各写一遍
        StatusTag(
            text = if (granted) "已授权" else "未授权",
            tone = if (granted) TagTone.POSITIVE else TagTone.ERROR,
        )
    }
}

// ---------------------------------------------------------------- 第 3 步：配对与连接

/** 已配对设备的展示模型：把 Android 的 BluetoothDevice 挡在 UI 外面，预览才能造数据。 */
internal data class OnboardingDevice(val name: String, val address: String)

@Composable
private fun PairStep(
    btGranted: Boolean,
    devices: List<OnboardingDevice>,
    selectedAddress: String?,
    linkState: LinkState,
    onSelect: (OnboardingDevice) -> Unit,
    onOpenBluetoothSettings: () -> Unit,
    onListen: () -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Spacing.gap),
    ) {
        Text(
            "两台手机都装好 DualLink：先在系统蓝牙里把两台手机配对，再回到这里连接。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (!btGranted) {
            SectionCard(
                title = "需要蓝牙权限",
                icon = rememberVectorPainter(Icons.Filled.Lock),
                trailing = { StatusTag("未授权", TagTone.ERROR) },
            ) {
                Text(
                    "请先回到上一步完成「蓝牙权限」，再回来配对。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            FilledTonalButton(
                onClick = onOpenBluetoothSettings,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_bluetooth),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(Spacing.iconText))
                Text("打开系统蓝牙配对")
            }

            SectionCard(
                title = "已配对设备",
                icon = painterResource(R.drawable.ic_link),
                trailing = {
                    when {
                        linkState == LinkState.CONNECTED -> StatusTag("已连接", TagTone.POSITIVE)
                        devices.isEmpty() -> StatusTag("未配对", TagTone.ERROR)
                        else -> StatusTag("已配对 ${devices.size} 台", TagTone.NEUTRAL)
                    }
                },
            ) {
                if (devices.isEmpty()) {
                    Text(
                        "还没有已配对设备。点上面的按钮去系统蓝牙里和另一台手机配对，完成后回到这里会自动刷新。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    devices.forEach { dev ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .selectable(
                                    selected = dev.address == selectedAddress,
                                    onClick = { onSelect(dev) },
                                )
                                .padding(vertical = 1.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = dev.address == selectedAddress,
                                onClick = { onSelect(dev) },
                            )
                            Text(dev.name, style = MaterialTheme.typography.bodyMedium)
                        }
                    }

                    Text(
                        "当前链路：${onboardingLinkText(linkState)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ConnectionActionRow(
                        canListen = linkState != LinkState.CONNECTED,
                        canConnect = linkState != LinkState.CONNECTED,
                        onListen = onListen,
                        onConnect = onConnect,
                        onDisconnect = onDisconnect,
                    )
                    Text(
                        "A 机点「监听」，B 机选中 A 点「连接」。还没连上也可以先完成后面的设置，之后在主页连接。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 第 4 步：通知使用权

@Composable
private fun NotificationStep(
    notifAccess: Boolean,
    postNotifOk: Boolean,
    openError: String,
    onOpenAccessSettings: () -> Unit,
    onOpenAppDetails: () -> Unit,
    onRequestPostNotif: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Spacing.gap),
    ) {
        Text(
            "DualLink 要读取本机通知，才能镜像到另一台手机。系统不允许弹窗申请通知使用权，只能在设置里手动打开。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // ---------------- 通知使用权 ----------------
        SectionCard(
            title = "通知使用权",
            icon = rememberVectorPainter(Icons.Filled.Notifications),
            trailing = {
                StatusTag(
                    text = if (notifAccess) "已开启" else "未开启",
                    tone = if (notifAccess) TagTone.POSITIVE else TagTone.ERROR,
                )
            },
        ) {
            if (notifAccess) {
                Text(
                    "已开启。收到通知后会按「通知镜像」的方向同步到对端。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                Text(
                    "点下面的按钮 → 在列表里找到 DualLink → 打开开关 → 返回这里会自动继续。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = onOpenAccessSettings,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.Notifications, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(Spacing.iconText))
                    Text("开启通知使用权")
                }

                // Android 13+ 侧载安装包：开关会是灰的（受限设置），必须先到应用详情右上角菜单放行。
                // 系统要求先在受限页面点一次开关触发提示，应用详情的 ⋮ 里才会出现「允许受限的设置」。
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(Spacing.inner),
                    verticalArrangement = Arrangement.spacedBy(Spacing.inner),
                ) {
                    Text(
                        "点 DualLink 弹出「系统已拒绝向此应用授予权限」？",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "这是 Android 13 及以上对直接装安装包（非应用商店）的限制，有的系统则表现为开关变灰、提示「受限设置」。解法：点下面按钮打开「应用详情」→ 右上角 ⋮ →「允许受限的设置」（部分系统写作「允许受限设置」）→ 验证锁屏密码，再回来重新点「开启通知使用权」打开开关。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "菜单里没有这一项？先在列表里点一次 DualLink 让系统弹出拒绝提示，再进应用详情。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = onOpenAppDetails,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(Spacing.iconText))
                        Text("打开应用详情（右上角 ⋮）")
                    }
                }
            }
            if (openError.isNotEmpty()) {
                Text(
                    openError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        // ---------------- 通知发送权限 ----------------
        SectionCard(
            title = "通知发送权限",
            icon = rememberVectorPainter(Icons.Filled.Notifications),
            trailing = {
                StatusTag(
                    text = if (postNotifOk) "已授权" else "未授权",
                    tone = if (postNotifOk) TagTone.POSITIVE else TagTone.ERROR,
                )
            },
        ) {
            if (postNotifOk) {
                Text(
                    "已授权。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                Text(
                    "用来在本机显示对端镜像过来的通知，以及保持后台连接的前台服务通知。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = onRequestPostNotif,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.Notifications, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(Spacing.iconText))
                    Text("允许发送通知")
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 第 5 步：后台可见（可选）

@Composable
private fun OverlayStep(
    overlayOk: Boolean,
    isMiui: Boolean,
    openError: String,
    onOpenOverlaySettings: () -> Unit,
    onOpenBackgroundStart: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Spacing.gap),
    ) {
        Text(
            "这一步是可选的，但建议打开：部分系统（ColorOS 17 实测）会在后台拦截剪贴板写入。没有这个权限时，收到对端剪贴板和镜像通知里的验证码只能弹提示等你点一下才写进剪贴板；授权后后台自动写入才能直接生效。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        SectionCard(
            title = "显示在其他应用上层",
            icon = painterResource(R.drawable.ic_shield),
            trailing = {
                StatusTag(
                    text = if (overlayOk) "已授权" else "未授权",
                    tone = if (overlayOk) TagTone.POSITIVE else TagTone.WARNING,
                )
            },
        ) {
            if (overlayOk) {
                Text(
                    "已授权，后台自动写入剪贴板（剪贴板同步 / 验证码复制）可以直接生效。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                Text(
                    "打开后：后台写剪贴板、回读校验与透明页补写都能通过系统的前台门，不再需要手动点提示。不打开也能正常使用，只是自动写入会被系统拦下。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = onOpenOverlaySettings,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(Spacing.iconText))
                    Text("去开启「显示在其他应用上层」")
                }
            }
            if (openError.isNotEmpty()) {
                Text(
                    openError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        if (isMiui) {
            SectionCard(
                title = "后台弹出界面（小米 / Redmi / POCO 额外需要）",
                icon = rememberVectorPainter(Icons.Filled.Settings),
            ) {
                Text(
                    "HyperOS / MIUI 即使开了「显示在其他应用上层」，后台拉起透明页补写仍可能被系统拦下，需要在同一权限编辑页里把「后台弹出界面」也设为允许。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(
                    onClick = onOpenBackgroundStart,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(Spacing.iconText))
                    Text("打开小米权限编辑页")
                }
            }
        }

        Text(
            "没开也可以直接点「下一步」，之后在「设置」页随时能补开这一项。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ---------------------------------------------------------------- 第 6 步：电池与后台

@Composable
private fun BatteryStep(
    guide: RomGuide.Guide,
    batteryOk: Boolean,
    openError: String,
    onRequestIgnore: () -> Unit,
    onOpenBackground: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(Spacing.gap),
    ) {
        Text(
            "系统会在熄屏后冻结后台应用。下面两步做完，DualLink 才能长时间保持连接。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // ---------------- 忽略电池优化（标准 API，所有 ROM 通用） ----------------
        SectionCard(
            title = "忽略电池优化",
            icon = painterResource(R.drawable.ic_battery),
            trailing = {
                StatusTag(
                    text = if (batteryOk) "已豁免" else "未豁免",
                    tone = if (batteryOk) TagTone.POSITIVE else TagTone.ERROR,
                )
            },
        ) {
            if (batteryOk) {
                Text(
                    "已加入电池优化白名单，不用再设置。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                Text(
                    "把 DualLink 设为「不受电池优化限制」。部分系统会跳到「省电策略」页，选择「无限制」效果相同。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = onRequestIgnore,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(Spacing.iconText))
                    Text("忽略电池优化")
                }
            }
        }

        // ---------------- 厂商后台 / 自启动引导 ----------------
        SectionCard(
            title = "后台与自启动（${guide.rom.short}）",
            icon = painterResource(R.drawable.ic_shield),
        ) {
            Text(
                "国产系统还会拦截自启动和后台运行，按下面的步骤把 DualLink 设为允许：",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            guide.steps.forEachIndexed { i, step ->
                Text("${i + 1}. $step", style = MaterialTheme.typography.bodySmall)
            }
            OutlinedButton(
                onClick = onOpenBackground,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(Spacing.iconText))
                Text("去开启后台权限")
            }
            if (openError.isNotEmpty()) {
                Text(
                    openError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }

        Text(
            "还没设置好也可以点「完成」，之后随时能在「设置」页里重新设置这两项。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ---------------------------------------------------------------- 工具

/** Android 12 以下不存在这两个权限，视为已授权，免得状态行显示红字误导。 */
private fun isPermGranted(ctx: Context, permission: String): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
    return ContextCompat.checkSelfPermission(ctx, permission) == PackageManager.PERMISSION_GRANTED
}

/** Compose 里拿到的 Context 可能是 ContextWrapper，逐层往里剥到 Activity。 */
private fun Context.findActivity(): Activity? {
    var cur: Context? = this
    while (cur != null) {
        if (cur is Activity) return cur
        cur = (cur as? ContextWrapper)?.baseContext
    }
    return null
}

/** API 33+ 才有 POST_NOTIFICATIONS 运行时权限；低版本默认有。 */
private fun postNotificationsGranted(ctx: Context): Boolean =
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) true
    else ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED

@Suppress("MissingPermission")
private fun bondedDevices(adapter: BluetoothAdapter?): List<BluetoothDevice> {
    val a = adapter ?: return emptyList()
    return try {
        a.bondedDevices?.sortedBy { it.safeName() } ?: emptyList()
    } catch (e: SecurityException) {
        emptyList()
    }
}

private fun onboardingLinkText(s: LinkState): String = when (s) {
    LinkState.IDLE -> "未连接"
    LinkState.LISTENING -> "等待对端连接"
    LinkState.CONNECTING -> "连接中"
    LinkState.CONNECTED -> "已连接"
    LinkState.RECONNECTING -> "重连中"
    LinkState.ERROR -> "出错"
}

// ---------------------------------------------------------------- 预览

private val previewGuide = RomGuide.Guide(
    rom = RomGuide.Rom.HYPER_OS,
    steps = listOf(
        "应用启动管理 → DualLink 设为「手动管理」并全部允许",
        "更多电池设置 → 关闭「休眠时断开连接」",
        "耗电排行 → DualLink 允许后台活动",
    ),
    intents = emptyList(),
    evidence = "预览",
)

@Preview(name = "首次引导外框 · 浅色", showBackground = true)
@Preview(name = "首次引导外框 · 深色", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun OnboardingShellPreview() {
    DualLinkTheme(dynamicColor = false) {
        OnboardingShell(
            step = OnboardingStep.ROLE,
            firstRun = true,
            onClose = {},
            onPrev = null,
            onNext = {},
            nextLabel = "下一步",
            showSkip = true,
            onSkip = {},
        ) { RoleStep(role = Role.PRIMARY, onSelect = {}) }
    }
}

@Preview(name = "角色步骤 · 浅色", showBackground = true)
@Preview(name = "角色步骤 · 深色", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun RoleStepPreview() {
    DualLinkTheme(dynamicColor = false) {
        Box(Modifier.padding(12.dp)) {
            RoleStep(role = Role.SECONDARY, onSelect = {})
        }
    }
}

@Preview(name = "蓝牙权限步骤 · 浅色", showBackground = true)
@Preview(name = "蓝牙权限步骤 · 深色", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun BluetoothStepPreview() {
    DualLinkTheme(dynamicColor = false) {
        Box(Modifier.padding(12.dp)) {
            BluetoothStep(
                guide = previewGuide,
                scanOk = true,
                connectOk = false,
                supportsNearbyPerm = true,
                permanentlyDenied = false,
                openError = "",
                onRequest = {},
                onOpenSettings = {},
            )
        }
    }
}

@Preview(name = "配对步骤 · 浅色", showBackground = true)
@Preview(name = "配对步骤 · 深色", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PairStepPreview() {
    DualLinkTheme(dynamicColor = false) {
        Box(Modifier.padding(12.dp)) {
            PairStep(
                btGranted = true,
                devices = listOf(
                    OnboardingDevice("泠的 Xiaomi 17 Max", "08:B3:39:96:25:F1"),
                    OnboardingDevice("Redmi Note 12 Turbo", "A4:E2:87:04:8F:D6"),
                ),
                selectedAddress = "08:B3:39:96:25:F1",
                linkState = LinkState.IDLE,
                onSelect = {},
                onOpenBluetoothSettings = {},
                onListen = {},
                onConnect = {},
                onDisconnect = {},
            )
        }
    }
}

@Preview(name = "通知步骤 · 浅色", showBackground = true)
@Preview(name = "通知步骤 · 深色", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun NotificationStepPreview() {
    DualLinkTheme(dynamicColor = false) {
        Box(Modifier.padding(12.dp)) {
            NotificationStep(
                notifAccess = false,
                postNotifOk = false,
                openError = "",
                onOpenAccessSettings = {},
                onOpenAppDetails = {},
                onRequestPostNotif = {},
            )
        }
    }
}

@Preview(name = "后台可见步骤 · 浅色", showBackground = true)
@Preview(name = "后台可见步骤 · 深色", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun OverlayStepPreview() {
    DualLinkTheme(dynamicColor = false) {
        Box(Modifier.padding(12.dp)) {
            OverlayStep(
                overlayOk = false,
                isMiui = true,
                openError = "",
                onOpenOverlaySettings = {},
                onOpenBackgroundStart = {},
            )
        }
    }
}

@Preview(name = "电池步骤 · 浅色", showBackground = true)
@Preview(name = "电池步骤 · 深色", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun BatteryStepPreview() {
    DualLinkTheme(dynamicColor = false) {
        Box(Modifier.padding(12.dp)) {
            BatteryStep(
                guide = previewGuide,
                batteryOk = false,
                openError = "",
                onRequestIgnore = {},
                onOpenBackground = {},
            )
        }
    }
}

@Preview(name = "权限状态行 · 浅色", showBackground = true)
@Preview(name = "权限状态行 · 深色", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun PermissionStateRowPreview() {
    DualLinkTheme(dynamicColor = false) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PermissionStateRow("附近设备（蓝牙扫描）", true)
            PermissionStateRow("蓝牙连接", false)
        }
    }
}
