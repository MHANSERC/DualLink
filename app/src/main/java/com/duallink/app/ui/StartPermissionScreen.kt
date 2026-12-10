package com.duallink.app.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.duallink.app.m0.requiredBtPermissions
import com.duallink.app.rom.NearbyPermGuide
import com.duallink.app.ui.theme.DualLinkTheme
import com.duallink.app.rom.RomGuide

/**
 * 首启「开始界面」：专门处理各 ROM 的「附近的设备」权限。
 *
 * 为什么单独做一页：Android 12+ 的 BLUETOOTH_SCAN / BLUETOOTH_CONNECT 是运行时权限，
 * 国产 ROM 又普遍把它摆在「权限 → 附近的设备」这种二级深处，用户在主页看到「扫描不到
 * 设备」时根本不知道该去哪开。把这一步前置，并在永久拒绝后给出该 ROM 的精确路径。
 *
 * 权限数组与判定**复用** m0/RfcommM0.kt 的 requiredBtPermissions() / hasBtPermissions()，
 * 本文件不另写一份，避免两处权限清单漂移。
 */
@Composable
fun StartPermissionScreen(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val activity = remember(ctx) { ctx.findActivity() }
    // Activity 本身不实现 LifecycleOwner，只有 ComponentActivity 才是
    val lifecycleOwner = remember(ctx) { ctx.findActivity() as? LifecycleOwner }
    val rom = remember { RomGuide.detect(ctx).rom }

    var scanOk by remember { mutableStateOf(isPermGranted(ctx, Manifest.permission.BLUETOOTH_SCAN)) }
    var connectOk by remember { mutableStateOf(isPermGranted(ctx, Manifest.permission.BLUETOOTH_CONNECT)) }
    // 是否已经发起过一次系统弹窗；用于区分「还没问过」和「问了被永久拒绝」
    var asked by remember { mutableStateOf(false) }
    // 从系统设置页返回时 shouldShowRequestPermissionRationale 不会触发重组，靠它手动踢一脚
    var tick by remember { mutableIntStateOf(0) }
    // 去系统设置失败时的中文提示（成功不提示）
    var openError by remember { mutableStateOf("") }

    val allOk = scanOk && connectOk
    val supportsNearbyPerm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val refresh: () -> Unit = {
        scanOk = isPermGranted(ctx, Manifest.permission.BLUETOOTH_SCAN)
        connectOk = isPermGranted(ctx, Manifest.permission.BLUETOOTH_CONNECT)
        tick++
    }

    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        asked = true
        refresh()
    }

    // 回到前台就刷新权限状态：用户可能是在系统设置里手动开的
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh()
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose { lifecycleOwner?.lifecycle?.removeObserver(observer) }
    }

    // 永久拒绝：弹过、没给、系统也不再弹说明框（两个权限要一起判断，只废一个也算废）
    val permanentlyDenied = remember(allOk, asked, tick, activity) {
        supportsNearbyPerm && !allOk && asked && activity != null &&
            !activity.shouldShowRequestPermissionRationale(Manifest.permission.BLUETOOTH_SCAN) &&
            !activity.shouldShowRequestPermissionRationale(Manifest.permission.BLUETOOTH_CONNECT)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp)
            .padding(top = 38.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("开始使用 DualLink", style = MaterialTheme.typography.titleLarge)
        Text(
            "需要「附近的设备」权限才能发现并连接另一台手机；本应用不读取你的位置信息。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // ---------------- 本机识别 + 该 ROM 的权限位置 ----------------
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("本机系统：${rom.label}", style = MaterialTheme.typography.labelLarge)
                Text(
                    "权限位置：${NearbyPermGuide.path(rom)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // ---------------- 权限状态 ----------------
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("权限状态", style = MaterialTheme.typography.labelLarge)
                PermissionStateRow("附近设备（蓝牙扫描）", scanOk)
                PermissionStateRow("蓝牙连接", connectOk)
            }
        }

        // ---------------- 操作区 ----------------
        if (!supportsNearbyPerm) {
            Text(
                "当前系统没有『附近的设备』权限，直接使用已配对设备",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else if (!allOk && !permanentlyDenied) {
            Button(
                onClick = { permLauncher.launch(requiredBtPermissions()) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("允许查找附近的设备")
            }
        } else if (!allOk && permanentlyDenied) {
            Text(
                "系统已不再弹窗，请到设置里手动开启",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
            Button(
                onClick = { openError = NearbyPermGuide.openNearbyPermSettings(ctx, rom) ?: "" },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("去系统设置开启")
            }
        } else {
            // 已经全给了，别让用户再点一次弹窗，直接放行
            Button(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("进入 DualLink")
            }
        }

        if (openError.isNotEmpty()) {
            Text(
                openError,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }

        // 「稍后」是全页最轻的层级，用 TextButton
        TextButton(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
            Text("稍后设置")
        }

        if (!supportsNearbyPerm) {
            Text(
                "Android 12 以下没有这项权限，直接用已配对的设备即可。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PermissionStateRow(name: String, granted: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(name, style = MaterialTheme.typography.bodyMedium)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = if (granted) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = if (granted) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.error
            )
            Text(
                if (granted) "已授权" else "未授权",
                style = MaterialTheme.typography.labelMedium,
                color = if (granted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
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
