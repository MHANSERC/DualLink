package com.duallink.app.ui

import android.content.Context
import android.content.res.Configuration
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.duallink.app.prefs.Prefs.homeCardOrder
import com.duallink.app.ui.components.SectionCard
import com.duallink.app.ui.components.StatusTag
import com.duallink.app.ui.theme.DualLinkTheme
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 主页上可以调整顺序的卡片（「设置 → 主页编辑」）。
 *
 * 权限提醒卡只在缺权限时出现、且是告警性质，固定在主页顶部，不在此列。
 * id 是落盘用的稳定标识：改名可以，改 id 等于换卡，旧顺序会按 [HomeLayout.normalize] 补回默认位。
 */
enum class HomeCard(val id: String, val label: String, val summary: String) {
    BATTERY("battery", "电量看板", "两台手机的电量与充电状态"),
    CONNECT("connect", "连接", "配对设备、连接与对端绑定"),
    ROLE("role", "本机角色", "主力机 / 备用机切换"),
    MIRROR("mirror", "通知镜像", "镜像开关、方向与消息同步应用"),
    MEDIA("media", "音乐控制", "对端播放控制、音量与控制方向"),
    HISTORY("history", "历史消息", "查看镜像到本机的通知历史（点开按会话查看）"),
}

/**
 * 主页卡片顺序的纯逻辑与落盘。
 *
 * 盘上只存卡片 id 的逗号串（[com.duallink.app.prefs.Prefs.homeCardOrder]），读回来必过 [normalize]：
 * 老版本升级、配置被改脏、以后新增或删掉卡片时，都能得到「恰好包含全部卡片、无重复」的顺序，
 * 而且用户已调好的相对顺序不丢——缺失的卡片按默认顺序补在末尾。
 */
object HomeLayout {

    /** 默认顺序：电量看板 → 连接 → 本机角色 → 通知镜像 → 音乐控制 → 历史消息（新卡按声明顺序补在末尾）。 */
    val defaultOrder: List<HomeCard> = HomeCard.entries.toList()

    /**
     * 把落盘的 id 串解析成合法顺序。
     *
     * - 空串 / null → 默认顺序；
     * - 未知 id、空段一律忽略；
     * - 重复 id 只保留第一次出现的位置；
     * - 合法 id 里缺少的卡片按默认顺序补在末尾（升级新增卡片时不会让旧配置把它弄丢）。
     */
    fun normalize(raw: String?): List<HomeCard> {
        val byId = HomeCard.entries.associateBy { it.id }
        val seen = mutableSetOf<HomeCard>()
        val result = mutableListOf<HomeCard>()
        raw?.split(',')?.forEach { part ->
            val card = byId[part.trim()]
            if (card != null && seen.add(card)) result += card
        }
        HomeCard.entries.forEach { if (it !in result) result += it }
        return result
    }

    /**
     * 把 [index] 位置的卡片移动 [delta] 格（-1 上移 / +1 下移）。
     *
     * 越界（首张上移、末张下移、index 不在范围内）原样返回入参，不抛异常。
     * 总是返回新列表，不修改入参。
     */
    fun move(order: List<HomeCard>, index: Int, delta: Int): List<HomeCard> {
        if (index !in order.indices) return order
        return moveTo(order, index, index + delta)
    }

    /**
     * 把 [fromIndex] 位置的卡片移到绝对落点 [toIndex]。
     *
     * 拖拽松手时用这个而不是 [move]：落点是「拖到第几行」，不是「移动几格」——把绝对值误当位移
     * 会让往上拖时不动、往下拖时多跳几格（2026-12-17 实机复现）。越界原样返回、不改入参。
     */
    fun moveTo(order: List<HomeCard>, fromIndex: Int, toIndex: Int): List<HomeCard> {
        if (fromIndex !in order.indices || toIndex !in order.indices) return order
        if (fromIndex == toIndex) return order
        val next = order.toMutableList()
        val card = next.removeAt(fromIndex)
        next.add(toIndex, card)
        return next
    }

    /**
     * 落位动画用：已知卡片在新顺序里的位置 [newIndex]，反推它在移动前的位置。
     *
     * [fromIndex] → [toIndex] 为本次移动（原地 / 未移动时传相同值）。非法下标原样返回。
     * 用途：提交新顺序后，各卡片按「旧位置 → 新槽位」的差值做残余平移，动画期间视觉上
     * 仍从旧位置出发，进度到 1 时平移归零正好落在新基础槽位上。
     */
    fun previousIndex(newIndex: Int, fromIndex: Int, toIndex: Int): Int = when {
        fromIndex == toIndex -> newIndex
        newIndex == toIndex -> fromIndex
        fromIndex < toIndex && newIndex in fromIndex until toIndex -> newIndex + 1
        fromIndex > toIndex && newIndex in (toIndex + 1)..fromIndex -> newIndex - 1
        else -> newIndex
    }

    /** 从本机配置读顺序；任何脏数据都由 [normalize] 兜底。 */
    fun load(ctx: Context): List<HomeCard> = normalize(ctx.homeCardOrder)

    /** 落盘顺序（只写被 [normalize] 认可的卡片 id）。 */
    fun save(ctx: Context, order: List<HomeCard>) {
        val clean = normalize(order.joinToString(",") { it.id })
        ctx.homeCardOrder = clean.joinToString(",") { it.id }
    }
}

/**
 * 设置页「主页编辑」卡片：长按任意一行后上下拖动，松手立即提交新顺序，同时播放落位动画。
 *
 * 每行等高 [RowSlotHeight]，落点 = 起点 + round(拖动位移 / 行高)。
 * - 拖动中：只有被拖的行跟着手指走（抬起：底色 + 阴影 + 置顶），数据顺序不动；
 * - 松手：**当场提交** `moveTo(from, to)`（不等动画结束），然后播一段 [Animatable] 进度 0→1：
 *   按 [HomeLayout.previousIndex] 反推每张卡在移动前的位置，以「旧视觉位置 − 新基础槽位」为
 *   残余平移，乘 (1 − 进度) 递减到 0。于是被拖的行从松手位置滑进新槽、被越过的行同时
 *   朝反方向滑一格让位「划开」；
 * - 进度到 1 时残余平移正好为 0，与提交后的基础布局逐像素重合，不会有「跳一下」。
 *
 * 用长按 + 拖动而不是直接按下滑动：设置页是 LazyColumn，直接滑应是滚页面；
 * 长按之后才进入拖拽，两者互不抢手势。
 */
@Composable
fun HomeOrderEditorCard(
    order: List<HomeCard>,
    onOrderChange: (List<HomeCard>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val rowHeight = RowSlotHeight
    val rowHeightPx = with(LocalDensity.current) { rowHeight.toPx() }
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    // 落位动画进度：0 = 松手瞬间，1 = 已落位
    val settleAnim = remember { Animatable(0f) }

    // 拖动起点（null = 未在拖动）与相对起点的纵向位移
    var dragFromIndex by remember { mutableStateOf<Int?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    // 落位动画（提交后播放）：起点行、终点行、松手瞬间的位移；-1 表示当前没在播
    var settleFromIndex by remember { mutableStateOf(-1) }
    var settleToIndex by remember { mutableStateOf(-1) }
    var settleFromY by remember { mutableFloatStateOf(0f) }
    var isSettling by remember { mutableStateOf(false) }

    // 手势协程里要读最新的 order / 回调，但不能把它们放进 pointerInput 的 key：
    // 主页其它状态每 1.2s 轮询一次会让父级重组、回调 lambda 换新实例，key 一变手势会被打断。
    val latestOrder by rememberUpdatedState(order)
    val latestOnOrderChange by rememberUpdatedState(onOrderChange)

    // 松手 / 手势被取消：先提交新顺序，再让动画从松手瞬间的位置过渡到新槽位。
    // cancelled = true 时落点强制为起点（只回弹，不改顺序）。
    val finishDrag: (Boolean) -> Unit = { cancelled ->
        val fromIndex = dragFromIndex
        if (fromIndex == null) {
            // 落位动画期间误触发的空手势，不干扰正在进行的动画
            dragOffsetY = 0f
        } else {
            val toIndex = if (cancelled) {
                fromIndex
            } else {
                (fromIndex + (dragOffsetY / rowHeightPx).roundToInt())
                    .coerceIn(0, latestOrder.lastIndex)
            }
            settleFromIndex = fromIndex
            settleToIndex = toIndex
            settleFromY = dragOffsetY
            dragFromIndex = null
            dragOffsetY = 0f
            isSettling = true
            // 提交不等动画：当场落盘 + 更新顺序，动画只做视觉过渡
            if (toIndex != fromIndex) {
                latestOnOrderChange(HomeLayout.moveTo(latestOrder, fromIndex, toIndex))
            }
            scope.launch {
                settleAnim.snapTo(0f)
                settleAnim.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(
                        // 跨的格数越多给的时间略长，但不超过 320ms
                        durationMillis = if (toIndex == fromIndex) {
                            160
                        } else {
                            (200 + 30 * abs(toIndex - fromIndex)).coerceAtMost(320)
                        },
                        easing = FastOutSlowInEasing,
                    ),
                )
                // 动画播完：基础位置已经就是终点，清掉残余状态不会产生视觉变化
                isSettling = false
                settleFromIndex = -1
                settleToIndex = -1
                settleFromY = 0f
                settleAnim.snapTo(0f)
            }
        }
    }

    SectionCard(
        title = "主页编辑",
        subtitle = "长按拖动调整主页卡片的显示顺序",
        icon = rememberVectorPainter(Icons.Filled.Home),
        trailing = { StatusTag("${order.size} 张卡片") },
        modifier = modifier,
    ) {
        Text(
            "按住任意一行上下拖动，松手后会滑到目标位置。权限提醒卡固定在主页顶部，不参与排序。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        // 每帧读到的落位进度（非动画期间恒为 0）
        val settleProgress = if (isSettling) settleAnim.value else 0f
        Column(Modifier.fillMaxWidth()) {
            order.forEachIndexed { index, card ->
                // 拖动中 = 手指按住的那行；落位动画中 = 刚落进新槽的那行（保持抬起观感）
                val isDragging = if (isSettling && settleFromIndex >= 0) {
                    index == settleToIndex
                } else {
                    dragFromIndex == index
                }
                val rowTranslationY = when {
                    // 落位动画（顺序已提交，index 是新位置）：从移动前的视觉位置滑到新基础槽位
                    isSettling && settleFromIndex >= 0 -> {
                        val oldIndex = HomeLayout.previousIndex(index, settleFromIndex, settleToIndex)
                        val oldTop = oldIndex * rowHeightPx +
                            if (oldIndex == settleFromIndex) settleFromY else 0f
                        (oldTop - index * rowHeightPx) * (1f - settleProgress)
                    }
                    // 拖动中：只有被拖的行跟手
                    isDragging -> dragOffsetY
                    else -> 0f
                }
                val rowModifier = Modifier
                    .fillMaxWidth()
                    .height(rowHeight)
                    .zIndex(if (isDragging) 1f else 0f)
                    .graphicsLayer { translationY = rowTranslationY }
                    .pointerInput(card.id, index, rowHeightPx) {
                        detectDragGesturesAfterLongPress(
                            onDragStart = {
                                // 落位动画还没播完时不接新手势，避免两个状态机打架
                                if (!isSettling) {
                                    dragFromIndex = index
                                    dragOffsetY = 0f
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                }
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                val fromIndex = dragFromIndex ?: return@detectDragGesturesAfterLongPress
                                // 限制在第一行到最后一行的范围内，拖不出卡片
                                val minOffset = -fromIndex * rowHeightPx
                                val maxOffset = (latestOrder.lastIndex - fromIndex) * rowHeightPx
                                dragOffsetY = (dragOffsetY + dragAmount.y).coerceIn(minOffset, maxOffset)
                            },
                            onDragEnd = { finishDrag(false) },
                            onDragCancel = { finishDrag(true) },
                        )
                    }

                Surface(
                    modifier = rowModifier,
                    shape = MaterialTheme.shapes.medium,
                    color = if (isDragging) {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    } else {
                        Color.Transparent
                    },
                    shadowElevation = if (isDragging) 6.dp else 0.dp,
                ) {
                    Box(Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${index + 1}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(24.dp)
                            )
                            Column(Modifier.weight(1f)) {
                                Text(
                                    card.label,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    card.summary,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                Icons.Filled.Menu,
                                contentDescription = "按住拖动调整顺序",
                                modifier = Modifier
                                    .padding(start = 8.dp)
                                    .size(20.dp),
                                tint = if (isDragging) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                        if (index < order.lastIndex) {
                            HorizontalDivider(Modifier.align(Alignment.BottomCenter))
                        }
                    }
                }
            }
        }
        OutlinedButton(
            onClick = { onOrderChange(HomeLayout.defaultOrder) },
            enabled = order != HomeLayout.defaultOrder && !isSettling && dragFromIndex == null,
            modifier = Modifier.fillMaxWidth()
        ) { Text("恢复默认顺序") }
    }
}

/** 拖动排序用的等高行槽位：两行文字（标题 + 摘要）与拖动图标正好放下，行高固定才好算落点。 */
private val RowSlotHeight = 56.dp

@Preview(name = "主页编辑 · 浅色", showBackground = true)
@Preview(name = "主页编辑 · 深色", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun HomeOrderEditorCardPreview() {
    DualLinkTheme(dynamicColor = false) {
        var order by remember { mutableStateOf(HomeLayout.defaultOrder) }
        Column(Modifier.fillMaxWidth()) {
            HomeOrderEditorCard(order = order, onOrderChange = { order = it })
        }
    }
}
