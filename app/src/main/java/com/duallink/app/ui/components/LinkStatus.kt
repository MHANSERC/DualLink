package com.duallink.app.ui.components

import android.content.res.Configuration
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.duallink.app.link.LinkState
import com.duallink.app.ui.theme.DualLinkTheme

/**
 * 链路状态胶囊：energy 圆点 + 状态文案。
 *
 * 颜色只用 M3 角色色（组件内不写死色值）：容器与文字色用 animateColorAsState 过渡，
 * 文案用 Crossfade 交叉淡化，不做位移 —— 工具型 App 的状态变化要可读，不要表演。
 */
@Composable
fun LinkStatusPill(
    state: LinkState,
    label: String,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val targetContainer = when (state) {
        LinkState.CONNECTED -> scheme.primaryContainer
        LinkState.ERROR -> scheme.errorContainer
        else -> scheme.surfaceContainerHighest
    }
    val targetContent = when (state) {
        LinkState.CONNECTED -> scheme.onPrimaryContainer
        LinkState.ERROR -> scheme.onErrorContainer
        else -> scheme.onSurfaceVariant
    }
    val container by animateColorAsState(
        targetValue = targetContainer,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "pill-container",
    )
    val content by animateColorAsState(
        targetValue = targetContent,
        animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
        label = "pill-content",
    )

    Surface(
        modifier = modifier,
        color = container,
        contentColor = content,
        shape = RoundedCornerShape(percent = 50),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LinkEnergyDot(state = state)
            Crossfade(
                targetState = label,
                animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec(),
                label = "pill-label",
            ) { text ->
                Text(text, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/**
 * energy 圆点：链路状态的视觉核心，语义来自设计参考里「系统在听 / 在思考 / 准备好了」。
 *
 * - IDLE / ERROR：静态灰点 / 红点，无光晕（没事发生就别发光）
 * - LISTENING / RECONNECTING：呼吸脉动（"系统在听"）
 * - CONNECTING：官方 LoadingIndicator（"在处理"），出现即取代脉动
 * - CONNECTED：一次性亮起后静止（"就绪"），不再循环
 *
 * 外框尺寸固定（dotSize × 2.5），状态切换时胶囊高度不抖动。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LinkEnergyDot(
    state: LinkState,
    modifier: Modifier = Modifier,
    dotSize: Dp = 8.dp,
) {
    val scheme = MaterialTheme.colorScheme
    val haloSize = dotSize * 2.5f
    Box(
        modifier = modifier.size(haloSize),
        contentAlignment = Alignment.Center,
    ) {
        when (state) {
            LinkState.CONNECTING -> LoadingIndicator(
                modifier = Modifier.size(haloSize),
                color = scheme.primary,
            )

            LinkState.LISTENING, LinkState.RECONNECTING -> {
                // 循环动画不走 motionScheme（那是给一次性过渡用的），这里手写 1.8s 呼吸
                val pulse by rememberInfiniteTransition(label = "link-pulse").animateFloat(
                    initialValue = 0.35f,
                    targetValue = 0.9f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 1800, easing = FastOutSlowInEasing),
                        repeatMode = RepeatMode.Reverse,
                    ),
                    label = "link-pulse-alpha",
                )
                val color = if (state == LinkState.LISTENING) scheme.primary else scheme.tertiary
                Box(
                    Modifier
                        .size(haloSize)
                        .clip(CircleShape)
                        .background(color.copy(alpha = pulse * 0.35f))
                )
                Box(Modifier.size(dotSize).clip(CircleShape).background(color))
            }

            LinkState.CONNECTED -> {
                // 进入该分支时从 0 收敛到 1，亮一次就停 —— 「答案就绪」不该一直闪
                // LaunchedEffect 不是 @Composable 作用域，spec 先在组合里取出来
                val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
                val glow = remember { Animatable(0f) }
                LaunchedEffect(Unit) {
                    glow.animateTo(1f, animationSpec = effects)
                }
                Box(
                    Modifier
                        .size(haloSize)
                        .clip(CircleShape)
                        .background(scheme.primary.copy(alpha = 0.22f * glow.value))
                )
                Box(Modifier.size(dotSize).clip(CircleShape).background(scheme.primary))
            }

            LinkState.IDLE -> Box(
                Modifier.size(dotSize).clip(CircleShape).background(scheme.onSurfaceVariant)
            )

            LinkState.ERROR -> Box(
                Modifier.size(dotSize).clip(CircleShape).background(scheme.error)
            )
        }
    }
}

@Preview(name = "状态胶囊 · 浅色", showBackground = true)
@Preview(name = "状态胶囊 · 深色", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun LinkStatusPillPreview() {
    DualLinkTheme(dynamicColor = false) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            LinkState.entries.forEach { state ->
                LinkStatusPill(state = state, label = state.name)
            }
        }
    }
}
