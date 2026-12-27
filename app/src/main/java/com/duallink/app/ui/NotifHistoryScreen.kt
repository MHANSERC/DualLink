package com.duallink.app.ui

import android.content.res.Configuration
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.duallink.app.R
import com.duallink.app.link.LinkHub
import com.duallink.app.notif.NotifHistory
import com.duallink.app.notif.NotifIcon
import com.duallink.app.notif.NotifRenderer
import com.duallink.app.prefs.Prefs.notifAvatarBadge
import com.duallink.app.ui.components.SectionCard
import com.duallink.app.ui.theme.DualLinkTheme
import com.duallink.app.ui.theme.Spacing
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 主页「历史消息」卡片：只显示会话数 / 消息数与入口按钮，点开进入历史消息二级页。
 *
 * 不在主页展示任何会话标题、来源应用或消息正文预览（主页最常被截图，预览会把聊天内容带到主页上）；
 * 应用图标与逐条内容都在点进去之后的二级页 / 会话历史页里。
 * 数据直接读 [NotifRenderer] 的内存历史（与镜像通知点击后进入的会话历史页同一份数据），
 * 靠 [NotifRenderer.historyVersion] 这个 Compose 状态感知新消息，不另起轮询。
 * 历史只在本机内存：进程被系统回收或重启后会清空，卡片与二级页都如实说明，不假装有数据。
 *
 * @param onOpen 点击按钮时回调；参数是这张卡片在窗口里的位置，二级页以它为起点长到整屏
 */
@Composable
fun NotifHistoryCard(onOpen: (Rect) -> Unit) {
    val version = NotifRenderer.historyVersion
    val sessions = remember(version) { NotifRenderer.sessions() }
    NotifHistoryCardContent(sessions = sessions, onOpen = onOpen)
}

/** 卡片主体（纯参数，便于预览）。 */
@Composable
private fun NotifHistoryCardContent(
    sessions: List<NotifHistory.Session>,
    onOpen: (Rect) -> Unit,
) {
    // 卡片在窗口里的位置：二级页的展开起点。布局完成前是 Rect.Zero（点了也无害，从左上角长开）
    var bounds by remember { mutableStateOf(Rect.Zero) }
    Spacer(Modifier.height(Spacing.gap))
    SectionCard(
        title = "历史消息",
        subtitle = "镜像到本机的通知历史（仅保存在本机内存）",
        icon = painterResource(R.drawable.ic_history),
        modifier = Modifier.onGloballyPositioned { bounds = it.boundsInRoot() },
    ) {
        if (sessions.isEmpty()) {
            Text(
                "还没有历史镜像消息",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            // 主页卡片只报会话数与总条数，不展示任何会话标题 / 消息正文预览：
            // 主页是最常被截图分享的界面，预览会把聊天内容带到主页上；内容点进二级页再看。
            val total = sessions.sumOf { it.entries.size }
            Text(
                "共 ${sessions.size} 个会话 · $total 条消息",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        FilledTonalButton(
            onClick = { onOpen(bounds) },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(
                Icons.AutoMirrored.Filled.List,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text("查看历史消息")
        }
    }
}

/**
 * 「历史消息」二级页：按会话列出镜像到本机的通知历史，每个会话带来源应用图标。
 *
 * - 行样式与通知卡对应：来源应用图标（+ 会话头像角标）+ 会话标题 + 应用名/条数/最近时间 + 最新一条预览；
 * - 点某个会话直接复用「点击镜像通知」的同一套入口（[NotifRenderer.historyIntent] →
 *   [com.duallink.app.notif.MirrorHistoryActivity]）：同样的会话历史页、同样的独立任务与返回行为；
 * - 数据仍读 [NotifRenderer.sessions] 同一份内存历史，新消息到达时列表实时刷新；
 * - 会话卡片支持左滑删除（[NotifRenderer.removeSession]）：只清本机内存里的这段会话历史，
 *   不撤通知栏里的镜像通知、也不通知对端；同一会话之后再来新消息会重新建一段历史；
 * - 空状态与页头写明仅保存在本机内存。
 */
@Composable
fun NotifHistoryScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val version = NotifRenderer.historyVersion
    val sessions = remember(version) { NotifRenderer.sessions() }
    NotifHistoryContent(
        sessions = sessions,
        onBack = onBack,
        onOpenSession = { session ->
            // 复用点通知打开历史页的 Intent（extras + NEW_TASK + 独立 taskAffinity）
            val err = runCatching {
                ctx.startActivity(
                    NotifRenderer.historyIntent(
                        ctx = ctx,
                        session = session.key,
                        title = session.title,
                        app = session.app,
                    )
                )
            }.exceptionOrNull()
            if (err != null) LinkHub.log("无法打开会话历史页：${err.message}")
        },
        onDeleteSession = { session ->
            // 左滑删除：只删本机内存里的这段历史（不撤通知栏镜像、不动对端）；
            // 日志只记条数，不记会话标题与正文，避免把聊天内容写进日志面板
            if (NotifRenderer.removeSession(session.key)) {
                LinkHub.log("🗑 已删除历史会话（${session.entries.size} 条消息）")
            }
        },
    )
}

/** 二级页主体（纯参数，便于预览）。 */
@Composable
private fun NotifHistoryContent(
    sessions: List<NotifHistory.Session>,
    onBack: () -> Unit,
    onOpenSession: (NotifHistory.Session) -> Unit,
    onDeleteSession: (NotifHistory.Session) -> Unit,
) {
    val total = sessions.sumOf { it.entries.size }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp)
            .padding(top = Spacing.pageTop, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("历史消息", style = MaterialTheme.typography.titleLarge)
                Text(
                    "镜像到本机的通知 · 仅保存在本机内存，重启应用或进程被回收后清空",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
        }

        if (sessions.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 24.dp),
                ) {
                    Text("还没有历史镜像消息", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "对端手机的通知镜像到本机后，会按会话记录在这里。\n历史只保存在本机内存，进程被系统回收后会清空。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        } else {
            Text(
                "共 ${sessions.size} 个会话 · $total 条消息，点会话查看全部 · 左滑删除",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 16.dp),
            ) {
                items(sessions, key = { it.key }) { session ->
                    SwipeToDeleteSession(
                        session = session,
                        onOpen = { onOpenSession(session) },
                        onDelete = { onDeleteSession(session) },
                    )
                }
            }
        }
    }
}

/** 一个会话卡片：来源应用图标 + 会话标题 + 最新一条预览；点击进入该会话的完整历史页。 */
@Composable
private fun SessionCard(
    session: NotifHistory.Session,
    onOpen: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onOpen),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SessionAppIcon(session = session, sizeDp = 44)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        session.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        timeLabel(session.lastTs),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    "${session.app} · ${session.entries.size} 条",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val latest = session.entries.lastOrNull()?.text.orEmpty()
                if (latest.isNotEmpty()) {
                    Text(
                        latest,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Icon(
                Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = "查看会话历史",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/**
 * 可左滑删除的会话卡片：按住卡片从右往左滑，露出红底「删除」；滑过阈值松手即删除该会话的历史。
 *
 * - 只允许从右往左滑（EndToStart）：起始→结束方向关闭，避免和二级页左侧边缘的返回手势打架；
 * - 删除回调走 Material3 1.5 的 `onDismiss`（不再用已废弃的 confirmValueChange 否决写法）：
 *   滑到阈值松手、动画落定到 EndToStart 后触发一次，由上层调 [NotifRenderer.removeSession] 把该会话
 *   从列表里移除；会话不存在时删除接口返回 false，重复触发也无害；
 * - 卡片本身仍是原来的 [SessionCard]（点击进会话历史页），滑动手势只接管水平拖拽。
 */
@Composable
private fun SwipeToDeleteSession(
    session: NotifHistory.Session,
    onOpen: () -> Unit,
    onDelete: () -> Unit,
) {
    val state = rememberSwipeToDismissBoxState()
    SwipeToDismissBox(
        state = state,
        backgroundContent = { SwipeDeleteBackground() },
        modifier = Modifier.fillMaxWidth(),
        enableDismissFromStartToEnd = false,
        enableDismissFromEndToStart = true,
        onDismiss = { value ->
            if (value == SwipeToDismissBoxValue.EndToStart) onDelete()
        },
    ) {
        SessionCard(session = session, onOpen = onOpen)
    }
}

/** 左滑露出的删除底：与卡片同圆角的 errorContainer 红底 + 靠右的删除图标与「删除」文字。 */
@Composable
private fun SwipeDeleteBackground() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.errorContainer),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Row(
            modifier = Modifier.padding(end = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Icon(
                Icons.Filled.Delete,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(20.dp),
            )
            Text(
                "删除",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
        }
    }
}

/**
 * 来源应用图标（+ 会话头像角标）：与镜像通知的 largeIcon 走同一个 [NotifIcon.largeIcon]。
 *
 * 本机装了来源应用时优先用本机图标；没装时用载荷带来的来源图标兜底；
 * 会话头像角标受本机「显示聊天头像角标」开关控制（关掉只留来源应用图标，和通知一致）。
 */
@Composable
private fun SessionAppIcon(
    session: NotifHistory.Session,
    sizeDp: Int,
) {
    val ctx = LocalContext.current
    val badgeOn = ctx.notifAvatarBadge
    val icon = remember(session.pkg, session.appIcon, session.avatar, badgeOn) {
        NotifIcon.largeIcon(
            ctx = ctx,
            pkg = session.pkg,
            avatarB64 = if (badgeOn) session.avatar else "",
            appIconB64 = session.appIcon,
        )?.asImageBitmap()
    }
    if (icon != null) {
        Image(
            bitmap = icon,
            contentDescription = session.app,
            modifier = Modifier.size(sizeDp.dp),
        )
    } else {
        Spacer(Modifier.size(sizeDp.dp))
    }
}

/** 消息时间标签：当天只给时分秒，跨天补上月日（历史可能跨很多天）。 */
private fun timeLabel(ts: Long): String {
    val now = Calendar.getInstance()
    val then = Calendar.getInstance().apply { timeInMillis = ts }
    val sameDay = now.get(Calendar.YEAR) == then.get(Calendar.YEAR) &&
        now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR)
    val pattern = if (sameDay) "HH:mm:ss" else "MM-dd HH:mm"
    return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(ts))
}

// ------------------------------------------------------------ 预览

private fun previewSessions(): List<NotifHistory.Session> = listOf(
    NotifHistory.Session(
        key = "com.tencent.mobileqq|0|张三",
        pkg = "com.tencent.mobileqq",
        app = "QQ",
        title = "张三",
        entries = listOf(
            NotifHistory.Entry("在吗", 1_790_000_000_000L),
            NotifHistory.Entry("今晚八点开黑，记得带上耳机", 1_790_000_120_000L),
        ),
    ),
    NotifHistory.Session(
        key = "com.tencent.mm|1|项目群",
        pkg = "com.tencent.mm",
        app = "微信",
        title = "项目群",
        entries = listOf(
            NotifHistory.Entry("李四: 文件已经发到邮箱了", 1_789_999_000_000L),
        ),
    ),
)

@Preview(name = "历史消息页 · 浅色", showBackground = true, widthDp = 360, heightDp = 720)
@Preview(
    name = "历史消息页 · 深色",
    showBackground = true,
    widthDp = 360,
    heightDp = 720,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun NotifHistoryScreenPreview() {
    DualLinkTheme(dynamicColor = false) {
        NotifHistoryContent(sessions = previewSessions(), onBack = {}, onOpenSession = {}, onDeleteSession = {})
    }
}

@Preview(name = "历史消息页 · 空状态", showBackground = true, widthDp = 360, heightDp = 720)
@Composable
private fun NotifHistoryScreenEmptyPreview() {
    DualLinkTheme(dynamicColor = false) {
        NotifHistoryContent(sessions = emptyList(), onBack = {}, onOpenSession = {}, onDeleteSession = {})
    }
}

@Preview(name = "历史消息卡片 · 浅色", showBackground = true, widthDp = 360)
@Preview(
    name = "历史消息卡片 · 深色",
    showBackground = true,
    widthDp = 360,
    uiMode = Configuration.UI_MODE_NIGHT_YES,
)
@Composable
private fun NotifHistoryCardPreview() {
    DualLinkTheme(dynamicColor = false) {
        Column(Modifier.padding(horizontal = Spacing.page, vertical = 8.dp)) {
            NotifHistoryCardContent(sessions = previewSessions(), onOpen = {})
        }
    }
}

@Preview(name = "历史消息卡片 · 空状态", showBackground = true, widthDp = 360)
@Composable
private fun NotifHistoryCardEmptyPreview() {
    DualLinkTheme(dynamicColor = false) {
        Column(Modifier.padding(horizontal = Spacing.page, vertical = 8.dp)) {
            NotifHistoryCardContent(sessions = emptyList(), onOpen = {})
        }
    }
}
