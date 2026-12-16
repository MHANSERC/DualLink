package com.duallink.app.ui.theme

import android.content.res.Configuration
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
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs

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
private fun Color.vivid(lightness: Float = 0.56f): Color {
    val hsl = toHslValues()
    return Color.hsl(hsl[0], (hsl[1] * 1.35f).coerceIn(0f, 1f), lightness)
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
