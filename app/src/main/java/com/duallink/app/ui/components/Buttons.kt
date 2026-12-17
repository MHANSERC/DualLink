package com.duallink.app.ui.components

import android.content.res.Configuration
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role as SemanticsRole
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.duallink.app.R
import com.duallink.app.model.Role
import com.duallink.app.ui.theme.DualLinkTheme
import com.duallink.app.ui.theme.LocalArt
import com.duallink.app.ui.theme.LocalEnergy
import com.duallink.app.ui.theme.energyBorder

/**
 * energy 主按钮：primary → tertiary 渐变容器。
 *
 * 全屏只允许两处（「连接」与「播放/暂停」），对应设计参考里「能量只在真正有用时出现」；
 * 两色交汇处自然出第三色，就是文中说的「1 + 1 = 3」。
 * 禁用态退回 M3 标准禁用外观（onSurface 12% 容器 + 38% 文字），不保留渐变。
 *
 * 美术模块开启且「能量发光」打开时，按钮外沿再加一圈发光描边与一层同色投影：
 * 描边走「主能量色 → 交汇第三色 → 第二能量色」，发光只落在按钮外沿，
 * 容器与文字仍是原来的角色色，对比度不受影响。
 *
 * [pulsing] 为 true 时（播放中用），这道静态描边换成贴着边线向内晕开的能量律动：
 * 边线上随机有小块的光此起彼伏，按钮中间不发光。美术模块关闭时它不起作用。
 */
@Composable
private fun EnergyButton(
    onClick: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    shape: Shape = ButtonDefaults.shape,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    pulsing: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val art = LocalArt.current
    val energy = LocalEnergy.current
    val glowing = art.enabled && art.glow && enabled
    val container: Brush = if (enabled) {
        Brush.linearGradient(listOf(scheme.primary, scheme.tertiary))
    } else {
        SolidColor(scheme.onSurface.copy(alpha = 0.12f))
    }
    val glowShadow = if (glowing) {
        Modifier.shadow(
            elevation = 10.dp,
            shape = shape,
            clip = false,
            ambientColor = energy.primary,
            spotColor = energy.primary,
        )
    } else {
        Modifier
    }
    // 播放中：边线换成向内晕开的律动柔光；没在播放：还是原来那道静态发光描边
    val rim = when {
        pulsing && enabled -> Modifier.energyBorder(active = true, shape = shape)
        glowing -> Modifier.border(1.5.dp, energy.rimBrush(), shape)
        else -> Modifier
    }
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            contentColor = scheme.onPrimary,
            disabledContainerColor = Color.Transparent,
            disabledContentColor = scheme.onSurface.copy(alpha = 0.38f),
        ),
        contentPadding = contentPadding,
        modifier = modifier
            .then(glowShadow)
            .background(container, shape)
            .then(rim),
        content = content,
    )
}

/**
 * 连接卡三键：监听（次）/ 连接（主，energy 点亮）/ 断开（危险，error 描边）。
 *
 * 启用条件与点击行为全部由调用方传入，本组件不碰任何业务逻辑。
 */
@Composable
fun ConnectionActionRow(
    canListen: Boolean,
    canConnect: Boolean,
    onListen: () -> Unit,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    // 三键并排还带图标，M3 默认 24dp 横向内边距会把文字挤掉，收窄到 10dp
    val padding = PaddingValues(horizontal = 10.dp)
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FilledTonalButton(
            onClick = onListen,
            enabled = canListen,
            contentPadding = padding,
            modifier = Modifier.weight(1f),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_bluetooth),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text("监听")
        }

        EnergyButton(
            onClick = onConnect,
            enabled = canConnect,
            contentPadding = padding,
            modifier = Modifier.weight(1f),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_link),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text("连接")
        }

        OutlinedButton(
            onClick = onDisconnect,
            colors = ButtonDefaults.outlinedButtonColors(contentColor = scheme.error),
            border = BorderStroke(1.dp, scheme.error),
            contentPadding = padding,
            modifier = Modifier.weight(1f),
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_link_off),
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text("断开")
        }
    }
}

/**
 * 单选分段行：用于「本机角色」「通知方向」「媒体方向」这类「当前取值」的选择。
 *
 * 原来的 FilterChip 语义是「过滤标签」，这里是「当前取值」，分段按钮才是 M3 的对应组件。
 * 不放图标：三段并排、文案已有 5 个字，再放对勾会把文字挤掉。
 */
@Composable
fun <T> SegmentedChoiceRow(
    options: List<T>,
    selected: T?,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    SingleChoiceSegmentedButtonRow(modifier = modifier) {
        options.forEachIndexed { index, option ->
            SegmentedButton(
                selected = option == selected,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size),
                icon = {},
                label = { Text(label(option), maxLines = 1) },
            )
        }
    }
}

/**
 * 媒体传输按钮组：上一首（浅灰圆形）/ 播放暂停（深色圆角矩形）/ 下一首（浅灰圆形）。
 *
 * 视觉按用户定稿（只放图标不放文字）：
 *  - 两侧：圆形按钮 + 深色图标；禁用态统一退回 onSurface 12% 容器 + 38% 图标；
 *  - 中间：深色圆角矩形（主题反转色 inverseSurface / inverseOnSurface，深色模式自动反转为浅底深图标）。
 * 颜色全部取 MaterialTheme.colorScheme，深浅色与动态取色下都成立。
 *
 * 美术模块开启且「能量发光」打开时，中间按钮外沿保留发光描边与同色投影；
 * [pulsing] 为 true（播放中）时边线换成贴着边线向内晕开的能量律动（art 关闭时不画）。
 * 播放/暂停图标随 playing 切换，用快规格 AnimatedContent —— 高频切换不该拖沓。
 */
@Composable
fun MediaTransportRow(
    playing: Boolean,
    enabled: Boolean,
    onPrev: () -> Unit,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    pulsing: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val art = LocalArt.current
    val energy = LocalEnergy.current
    val centerShape = RoundedCornerShape(18.dp)
    val glowing = art.enabled && art.glow && enabled
    val glowShadow = if (glowing) {
        Modifier.shadow(
            elevation = 10.dp,
            shape = centerShape,
            clip = false,
            ambientColor = energy.primary,
            spotColor = energy.primary,
        )
    } else {
        Modifier
    }
    val rim = when {
        pulsing && enabled -> Modifier.energyBorder(active = true, shape = centerShape)
        glowing -> Modifier.border(1.5.dp, energy.rimBrush(), centerShape)
        else -> Modifier
    }
    val centerContainer = if (enabled) scheme.inverseSurface else scheme.onSurface.copy(alpha = 0.12f)
    val centerContent = if (enabled) scheme.inverseOnSurface else scheme.onSurface.copy(alpha = 0.38f)

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TransportRoundButton(
            onClick = onPrev,
            enabled = enabled,
            iconRes = R.drawable.ic_skip_previous,
            contentDescription = "上一首",
        )

        Box(
            modifier = Modifier
                .size(width = 100.dp, height = 56.dp)
                .then(glowShadow)
                .clip(centerShape)
                .background(centerContainer)
                .then(rim)
                .clickable(enabled = enabled, role = SemanticsRole.Button, onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) {
            // transitionSpec 不是 @Composable 作用域，spec 必须先在组合里取出来
            val fastSpatial = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
            val fastEffects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
            AnimatedContent(
                targetState = playing,
                transitionSpec = {
                    (scaleIn(animationSpec = fastSpatial) + fadeIn(animationSpec = fastEffects)) togetherWith
                        (scaleOut(animationSpec = fastSpatial) + fadeOut(animationSpec = fastEffects))
                },
                label = "play-pause",
            ) { isPlaying ->
                Icon(
                    painter = painterResource(
                        if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play
                    ),
                    contentDescription = if (isPlaying) "暂停" else "播放",
                    tint = centerContent,
                    modifier = Modifier.size(34.dp),
                )
            }
        }

        TransportRoundButton(
            onClick = onNext,
            enabled = enabled,
            iconRes = R.drawable.ic_skip_next,
            contentDescription = "下一首",
        )
    }
}

/** 媒体控制两侧的圆形按钮：56dp 圆形浅灰底 + 深色图标，只放图标不放文字。 */
@Composable
private fun TransportRoundButton(
    onClick: () -> Unit,
    enabled: Boolean,
    iconRes: Int,
    contentDescription: String,
) {
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(56.dp)
            .clip(CircleShape)
            .background(
                if (enabled) scheme.surfaceContainerHighest else scheme.onSurface.copy(alpha = 0.12f)
            )
            .clickable(enabled = enabled, role = SemanticsRole.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            tint = if (enabled) scheme.onSurface else scheme.onSurface.copy(alpha = 0.38f),
            modifier = Modifier.size(32.dp),
        )
    }
}

@Preview(name = "连接三键 · 浅色", showBackground = true)
@Preview(name = "连接三键 · 深色", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun ConnectionActionRowPreview() {
    DualLinkTheme(dynamicColor = false) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ConnectionActionRow(
                canListen = true,
                canConnect = true,
                onListen = {},
                onConnect = {},
                onDisconnect = {},
            )
            ConnectionActionRow(
                canListen = true,
                canConnect = false,
                onListen = {},
                onConnect = {},
                onDisconnect = {},
            )
        }
    }
}

@Preview(name = "分段选择 · 浅色", showBackground = true)
@Preview(name = "分段选择 · 深色", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun SegmentedChoiceRowPreview() {
    DualLinkTheme(dynamicColor = false) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SegmentedChoiceRow(
                options = Role.entries,
                selected = Role.PRIMARY,
                label = { it.label },
                onSelect = {},
            )
        }
    }
}

@Preview(name = "媒体传输 · 浅色", showBackground = true)
@Preview(name = "媒体传输 · 深色", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun MediaTransportRowPreview() {
    DualLinkTheme(dynamicColor = false) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            MediaTransportRow(playing = false, enabled = true, onPrev = {}, onToggle = {}, onNext = {})
            MediaTransportRow(playing = true, enabled = false, onPrev = {}, onToggle = {}, onNext = {})
        }
    }
}
