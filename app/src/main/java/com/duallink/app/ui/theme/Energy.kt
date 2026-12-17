package com.duallink.app.ui.theme

import android.content.res.Configuration
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * energy 色板：从当前配色里派生出的三个「发光色」。
 *
 * 指导里的做法是给每个核心色手配一个高亮对应色（提亮时向相邻色相偏移），
 * 两色交汇处再叠出第三色。这里把它编码成规则：
 * - [primary] / [secondary] 是主色与辅色各自的高亮对应色；
 * - [third] 是两者加色混合的结果（1 + 1 = 3）。
 *
 * 三个色只用于发光、描边、叠层这类**不承载文字**的地方；
 * 文字与容器仍用 M3 角色色，对比度交给库把关。
 */
@Immutable
data class EnergyPalette(
    val primary: Color,
    val secondary: Color,
    val third: Color,
) {
    /** 一层向外淡出的光晕：中心是 [primary]，到 [radius] 处淡到全透明。 */
    fun haloBrush(center: Offset, radius: Float, alpha: Float = 0.22f): Brush = Brush.radialGradient(
        colors = listOf(primary.copy(alpha = alpha), primary.copy(alpha = 0f)),
        center = center,
        radius = radius,
    )

    /** 描边用的能量渐变：主能量色 → 交汇第三色 → 第二能量色。 */
    fun rimBrush(start: Offset = Offset.Zero, end: Offset = Offset.Infinite): Brush =
        Brush.linearGradient(
            colors = listOf(primary, third, secondary),
            start = start,
            end = end,
        )
}

/** energy 色板下发通道。始终由 [DualLinkTheme] 提供，预览里缺省用静态兜底配色派生。 */
val LocalEnergy = staticCompositionLocalOf { energyPaletteOf(LightColorScheme, dark = false) }

/**
 * 按 hue-shift 规则把一个颜色换成它的高亮对应色。
 *
 * 指导里点名了两条偏移方向：蓝往电光青偏、红往暖粉偏；其余色相只提亮、不转色相。
 * 提亮不是沿线性曲线插值（那样浅色会发灰），而是把亮度往白推一段、饱和度同时抬高，
 * 让浅色保持鲜亮。
 */
fun Color.energyShift(dark: Boolean): Color {
    val hsl = toHslValues()
    val hue = hsl[0]
    val saturation = hsl[1]
    val lightness = hsl[2]
    val shiftedHue = when {
        // 蓝 → 电光青
        hue in 200f..270f -> lerpHue(hue, 186f, 0.45f)
        // 红 → 暖粉（跨 0° 取最短路径）
        hue >= 325f || hue <= 25f -> lerpHue(hue, 338f, 0.4f)
        else -> hue
    }
    // 深色模式下底色本来就暗，提亮幅度收一点，免得发光色在暗底上刺眼
    val lift = if (dark) 0.26f else 0.36f
    val liftedLightness = (lightness + (1f - lightness) * lift).coerceIn(0f, 0.94f)
    val boostedSaturation = (saturation * 1.25f).coerceAtMost(1f)
    return Color.hsl(shiftedHue, boostedSaturation, liftedLightness)
}

/** sRGB → HSL，返回 [色相 0..360, 饱和度 0..1, 亮度 0..1]。库里只有反方向的 `Color.hsl`。 */
private fun Color.toHslValues(): FloatArray {
    val r = red
    val g = green
    val b = blue
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val lightness = (max + min) / 2f
    val delta = max - min
    // 灰阶没有色相与饱和度，直接按 0 处理（`Color.hsl` 要求三个值都在合法区间内）
    if (delta <= 0f) return floatArrayOf(0f, 0f, lightness.coerceIn(0f, 1f))
    val saturation = (delta / (1f - abs(2f * lightness - 1f))).coerceIn(0f, 1f)
    val rawHue = when (max) {
        r -> 60f * (((g - b) / delta) % 6f)
        g -> 60f * ((b - r) / delta + 2f)
        else -> 60f * ((r - g) / delta + 4f)
    }
    val hue = if (rawHue < 0f) rawHue + 360f else rawHue
    return floatArrayOf(hue.coerceIn(0f, 360f), saturation, lightness.coerceIn(0f, 1f))
}

/** 两个色相加色混合；溢出时按最大通道等比缩回，保留色相而不是削成白色。 */
private fun additive(a: Color, b: Color): Color {
    val r = a.red + b.red
    val g = a.green + b.green
    val bl = a.blue + b.blue
    val peak = maxOf(r, g, bl)
    val k = if (peak > 1f) 1f / peak else 1f
    return Color(r * k, g * k, bl * k)
}

/** 色相插值走最短路径，结果始终落在 0..360。 */
private fun lerpHue(from: Float, to: Float, t: Float): Float {
    val delta = ((to - from + 540f) % 360f) - 180f
    return (((from + delta * t) % 360f) + 360f) % 360f
}

/** 从当前配色派生 energy 色板。主色取 [ColorScheme.primary]，第二色取 [ColorScheme.tertiary]。 */
fun energyPaletteOf(scheme: ColorScheme, dark: Boolean): EnergyPalette {
    val primary = scheme.primary.energyShift(dark)
    val secondary = scheme.tertiary.energyShift(dark)
    return EnergyPalette(primary = primary, secondary = secondary, third = additive(primary, secondary))
}

/**
 * 环境光：页面最底层的一层极淡能量光晕。
 *
 * 静态、不随时间动——工具型界面里 energy 只在有用时出现，一层常驻的光晕就够了，
 * 不该让整页一直在呼吸。关闭美术模块或「环境光」设置时原样返回，不留任何绘制。
 */
@Composable
fun Modifier.energyAmbient(): Modifier {
    val art = LocalArt.current
    val energy = LocalEnergy.current
    if (!art.enabled || !art.ambient) return this
    return this.drawBehind {
        // 顶部居中：主能量色；右下角：第二能量色。两层都极淡，叠在一起也只是给底色一点温度
        drawRect(
            brush = energy.haloBrush(center = Offset(size.width * 0.5f, 0f), radius = size.width * 0.95f, alpha = 0.10f),
            blendMode = BlendMode.Plus,
        )
        drawRect(
            brush = Brush.radialGradient(
                colors = listOf(energy.secondary.copy(alpha = 0.07f), energy.secondary.copy(alpha = 0f)),
                center = Offset(size.width, size.height),
                radius = size.width * 0.85f,
            ),
            blendMode = BlendMode.Plus,
        )
    }
}

/**
 * 能量律动边框：贴着形状边线向内晕开的一圈柔光。
 *
 * 指导里 energy 是把看不见的运算变成看得见的存在：充电是在进能量，播放是在出能量，
 * 两者都是「此刻正在进行」，所以共用同一套律动，而不是各画各的。
 * 光只贴着边线——最亮在边线上，往里很快淡到没有，内容区中间不发光。
 * 律动是随机小面积起伏，不是整圈一闪一闪：边线上隔一段就有小块的光此起彼伏，
 * 每一团都是慢慢鼓起来、慢慢落下去，像呼吸一样；底下垫一层很淡的底光，边线始终看得见。
 *
 * - [active] 为 false、美术模块关闭或「能量发光」关掉时原样返回，不留任何绘制；
 * - 动画值只在绘制阶段读（drawWithContent），每帧不触发重组；
 * - 预渲染的隐藏页不该空转动画：调用方要把「页面此刻看得见」并进 [active] 再传进来。
 *
 * @param shape 边线形状，必须与元素本身的形状一致，否则光会画到元素外面去
 * @param strength 亮度倍数；同一屏里有多处律动时，用它分主次
 * @param weight 按边线上该点的横向位置给亮度加权（0 左缘 ~ 1 右缘）：
 *   想让某一侧起伏更足，就给那一侧更大的值
 */
@Composable
fun Modifier.energyBorder(
    active: Boolean,
    shape: Shape,
    strength: Float = 1f,
    weight: (Float) -> Float = { 1f },
): Modifier {
    val art = LocalArt.current
    if (!active || !art.enabled || !art.glow) return this
    // 柔光用同色相的鲜亮中明度色：发光色本身偏浅，铺开后只剩一片灰白，出不来参考图里那种通透的蓝
    val glowColor = MaterialTheme.colorScheme.primary.vivid(lightness = 0.62f, saturationBoost = 1.7f)
    // 每个元素实例一组固定的随机初相：光团先出现在哪各不相同，重组时不会换一套
    val seeds = remember { FloatArray(3) { Random.nextFloat() } }
    val edge = remember { EdgeCache() }
    // 所有光斑共用一张柔光贴图：圆心最亮，往外按固定的曲线淡到没有
    val glowRadius = with(LocalDensity.current) { GlowRadius.toPx() }
    val glowBrush = remember(glowColor, glowRadius) {
        Brush.radialGradient(
            colorStops = arrayOf(
                0f to glowColor,
                0.25f to glowColor.copy(alpha = 0.72f),
                0.5f to glowColor.copy(alpha = 0.38f),
                0.75f to glowColor.copy(alpha = 0.12f),
                1f to Color.Transparent,
            ),
            center = Offset.Zero,
            radius = glowRadius,
        )
    }
    // 相位匀速走完一圈后从头再来；每个色标的起伏快慢都是整数倍，循环处接得上
    val phase by rememberInfiniteTransition(label = "energy-pulse").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = FlickerCycleMillis, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "energy-pulse-phase",
    )
    return this.drawWithContent {
        drawContent()
        val outline = shape.createOutline(size, layoutDirection, this)
        // 光斑圆心落在边线上、外侧那一半裁掉：只留贴着边线往里晕开的那一半
        clipPath(outline.toPath()) {
            edge.of(size, outline)
            for (j in 0 until FlickerStops) {
                val along = j.toFloat() / FlickerStops
                // 三路波叠出每一处的亮度：两路反向的慢波决定「哪一处会亮」，
                // 一路稍快的细波让各处快慢不那么整齐
                val waveA = sin(TwoPi * (WaveACount * along - WaveASpeed * phase) + seeds[0])
                val waveB = sin(TwoPi * (WaveBCount * along + WaveBSpeed * phase) + seeds[1])
                val waveC = sin(TwoPi * (WaveCCount * along - WaveCSpeed * phase) + seeds[2])
                val noise = 0.5f + 0.5f * (0.5f * waveA + 0.3f * waveB + 0.2f * waveC)
                // 亮度在噪声的 0.45~0.9 之间平滑过渡：出现和消失都是慢慢鼓起来、慢慢落下去
                val patch = smoothstep(0.45f, 0.9f, noise)
                val level = weight(edge.across[j]) * (FlickerBase + (1f - FlickerBase) * patch)
                if (level < 0.01f) continue
                // 每一处是一颗圆心在边线上的柔光球：往哪个方向都是平滑淡出，没有棱线
                val point = edge.points[j]
                translate(left = point.x, top = point.y) {
                    drawCircle(
                        brush = glowBrush,
                        radius = glowRadius,
                        center = Offset.Zero,
                        alpha = (BlobAlpha * level * strength).coerceAtMost(1f),
                    )
                }
            }
        }
    }
}

/** 单颗光斑的半径：圆心在边线上，所以往里晕进去的深度就是它。 */
private val GlowRadius = 22.dp

/** 单颗光斑圆心处的透明度。相邻几颗叠在一起，边线上累计约六七成亮度。 */
private const val BlobAlpha = 0.5f

/** 形状轮廓转成路径，用来把发光裁在形状以内。 */
private fun Outline.toPath(): Path = when (this) {
    is Outline.Rounded -> Path().apply { addRoundRect(roundRect) }
    is Outline.Rectangle -> Path().apply { addRect(rect) }
    is Outline.Generic -> path
}

/** 沿边线分多少段各自起伏。 */
private const val FlickerStops = 96

/** 相位走完一圈的时间；波的快慢都是整数倍，所以循环处接得上。 */
private const val FlickerCycleMillis = 6000

/** 底光占满亮度的比例：没有哪一块亮起来时，边线也留一层很淡的光。 */
private const val FlickerBase = 0.2f

/** 一整圈（弧度）。 */
private const val TwoPi = 6.2831855f

// 三路波：A、B 反向慢行，决定光团出现在哪；C 稍快，让各处快慢不那么整齐。
// 波数与快慢都是整数，绕一圈回到起点时接得上。
private const val WaveACount = 3f
private const val WaveASpeed = 1f
private const val WaveBCount = 5f
private const val WaveBSpeed = 1f
private const val WaveCCount = 2f
private const val WaveCSpeed = 2f

/**
 * 边线采样点：沿边线等弧长取一圈光斑圆心，并记下每个圆心横向落在哪。
 *
 * 按弧长取点，光斑在四条边上才一样大。结果按尺寸缓存，尺寸不变就不再算。
 */
private class EdgeCache {
    private var key: Size? = null

    /** 沿边线等弧长分布的一圈光斑圆心。 */
    var points = Array(0) { Offset.Zero }
        private set

    /** 每个圆心横向落在哪，0 左缘 ~ 1 右缘。 */
    var across = FloatArray(0)
        private set

    fun of(size: Size, outline: Outline): EdgeCache {
        if (key != size || points.size != FlickerStops) {
            key = size
            // 非圆角形状按外接矩形取点：光反正裁在形状以内，位置差不了多少
            val rect = (outline as? Outline.Rounded)?.roundRect
                ?: RoundRect(0f, 0f, size.width, size.height, CornerRadius.Zero)
            points = Array(FlickerStops) { j -> roundedRectPoint(rect, j.toFloat() / FlickerStops) }
            across = FloatArray(FlickerStops) { j -> (points[j].x / size.width).coerceIn(0f, 1f) }
        }
        return this
    }
}

/** 圆角矩形边线上弧长占比 [along] 处的点：从右缘正中出发，顺时针走。 */
private fun roundedRectPoint(rect: RoundRect, along: Float): Offset {
    val tl = rect.topLeftCornerRadius.x
    val tr = rect.topRightCornerRadius.x
    val br = rect.bottomRightCornerRadius.x
    val bl = rect.bottomLeftCornerRadius.x
    val quarter = TwoPi / 4f
    val rightLen = (rect.height - tr - br).coerceAtLeast(0f)
    val bottomLen = (rect.width - bl - br).coerceAtLeast(0f)
    val leftLen = (rect.height - tl - bl).coerceAtLeast(0f)
    val topLen = (rect.width - tl - tr).coerceAtLeast(0f)
    val arcBr = quarter * br
    val arcBl = quarter * bl
    val arcTl = quarter * tl
    val arcTr = quarter * tr
    var rest = along * (rightLen + bottomLen + leftLen + topLen + arcBr + arcBl + arcTl + arcTr)

    val rightHalf = rightLen / 2f
    if (rest <= rightHalf) return Offset(rect.right, rect.top + rect.height / 2f + rest)
    rest -= rightHalf
    if (arcBr > 0f && rest <= arcBr) {
        val a = rest / br
        return Offset(rect.right - br + br * cos(a), rect.bottom - br + br * sin(a))
    }
    rest -= arcBr
    if (rest <= bottomLen) return Offset(rect.right - br - rest, rect.bottom)
    rest -= bottomLen
    if (arcBl > 0f && rest <= arcBl) {
        val a = rest / bl
        return Offset(rect.left + bl - bl * sin(a), rect.bottom - bl + bl * cos(a))
    }
    rest -= arcBl
    if (rest <= leftLen) return Offset(rect.left, rect.bottom - bl - rest)
    rest -= leftLen
    if (arcTl > 0f && rest <= arcTl) {
        val a = rest / tl
        return Offset(rect.left + tl - tl * cos(a), rect.top + tl - tl * sin(a))
    }
    rest -= arcTl
    if (rest <= topLen) return Offset(rect.left + tl + rest, rect.top)
    rest -= topLen
    if (arcTr > 0f && rest <= arcTr) {
        val a = rest / tr
        return Offset(rect.right - tr + tr * sin(a), rect.top + tr - tr * cos(a))
    }
    rest -= arcTr
    return Offset(rect.right, rect.top + tr + rest)
}

/** 把噪声的中间段压平、两头拉顺：只有越过 [from] 的那一截才逐渐亮起来。 */
private fun smoothstep(from: Float, to: Float, x: Float): Float {
    val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/**
 * energy 标记：两片几何面交叠，交汇处用加色混合点亮出第三种颜色。
 *
 * 指导里图标的原则是「形状先于颜色」与「叠层出第三色」：轮廓要一眼认得出，
 * 颜色只在面与面交汇的地方被「点亮」。这里取最简的两片圆面，不抢标题的注意力。
 *
 * 两片底面用普通叠放（浅色背景上也能看清），只有交汇处才加色——
 * 把两片发光色整片相加会直接削成白色，第三色反而看不出来。
 */
@Composable
fun EnergyMark(
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
) {
    val scheme = MaterialTheme.colorScheme
    val left = scheme.primary.vivid()
    val right = scheme.tertiary.vivid()
    Canvas(modifier.size(size)) {
        val radius = this.size.minDimension * 0.36f
        val cy = this.size.height * 0.5f
        val leftCenter = Offset(this.size.width * 0.30f, cy)
        val rightCenter = Offset(this.size.width * 0.70f, cy)
        drawCircle(color = left, radius = radius, center = leftCenter)
        drawCircle(color = right, radius = radius, center = rightCenter)
        // 交汇处：裁到右面之内，把左面再叠一次（加色），点亮出第三色
        val rightFace = Path().apply {
            addOval(Rect(rightCenter - Offset(radius, radius), rightCenter + Offset(radius, radius)))
        }
        clipPath(rightFace) {
            drawCircle(
                color = left.copy(alpha = 0.45f),
                radius = radius,
                center = leftCenter,
                blendMode = BlendMode.Plus,
            )
        }
    }
}

/** 取同色相的鲜亮中明度色：标记的底面用它，交汇处相加后才不会削成白色。 */
private fun Color.vivid(lightness: Float = 0.56f, saturationBoost: Float = 1.35f): Color {
    val hsl = toHslValues()
    return Color.hsl(hsl[0], (hsl[1] * saturationBoost).coerceIn(0f, 1f), lightness)
}

/** 预览用：一排色块把 hue-shift 的结果摆出来看。 */
@Composable
private fun EnergySwatchRow() {
    val energy = LocalEnergy.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        listOf(
            "主色" to MaterialTheme.colorScheme.primary,
            "主能量" to energy.primary,
            "交汇" to energy.third,
            "第二能量" to energy.secondary,
            "辅色" to MaterialTheme.colorScheme.tertiary,
        ).forEach { (label, color) ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(28.dp).clip(CircleShape).drawBehind { drawRect(color) })
                Text(label, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Preview(name = "energy 标记与色板 · 浅色", showBackground = true)
@Preview(name = "energy 标记与色板 · 深色", showBackground = true, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
private fun EnergyPreview() {
    DualLinkTheme(dynamicColor = false, art = ArtConfig(enabled = true)) {
        Column(
            Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                EnergyMark()
                Text("DualLink", style = MaterialTheme.typography.titleLarge)
            }
            EnergySwatchRow()
        }
    }
}
