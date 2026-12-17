package com.duallink.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * DualLink 主题。
 *
 * - 配色：API 31+ 走 Material You 动态取色；低版本与关闭动态取色时用 [LightColorScheme] /
 *   [DarkColorScheme] 静态兜底（方案 §6.2）。
 * - 动效：挂 Expressive 主题与 [MotionScheme.expressive]，全局动效统一从
 *   `MaterialTheme.motionScheme` 取 spec（方案 §6.1）。
 * - 美术模块：[art] 默认读 [ArtState]，由模块页的开关实时驱动。开启时下发 energy 色板
 *   （[LocalEnergy]）与美术配置（[LocalArt]），并换成字重/字距对齐过的 [ArtTypography]；
 *   配色来源不变，仍是上面的动态取色。关闭时三者都不提供额外内容，界面与模块加入前一致。
 * - ⚠️ 必须显式传 colorScheme：`MaterialExpressiveTheme` 的 colorScheme 为 null 时会落到
 *   `expressiveLightColorScheme()`，深色模式会直接丢掉。
 *
 * 原有参数签名保持不变，调用方（MainActivity / 预览）无需改动；预览可显式传 [art] 看效果。
 */
@Composable
fun DualLinkTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // Dynamic color is available on Android 12+
    dynamicColor: Boolean = true,
    art: ArtConfig = ArtState.config,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    CompositionLocalProvider(
        LocalArt provides art,
        LocalEnergy provides energyPaletteOf(colorScheme, darkTheme),
    ) {
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            motionScheme = MotionScheme.expressive(),
            typography = if (art.enabled) ArtTypography else Typography,
            content = content,
        )
    }
}

/**
 * 全应用统一的间距令牌。
 *
 * 改造前每个页面各写各的：页面边距 14dp、卡片内边距 12dp、卡片间距 8dp，
 * 卡片内部又混用 4 / 5 / 6dp —— 视觉上「每张卡都差不多、但又差一点」。
 * 这里收敛成几个值，后续页面只从这里取，不再写裸 dp。
 */
object Spacing {
    /** 页面左右边距。 */
    val page = 16.dp

    /** 页面顶部（状态栏之下）的留白。 */
    val pageTop = 8.dp

    /** 页面底部留白。 */
    val pageBottom = 16.dp

    /** 卡片内边距。 */
    val card = 16.dp

    /** 卡片与卡片之间。 */
    val gap = 12.dp

    /** 卡片内元素之间。 */
    val inner = 8.dp

    /** 标题与紧贴的副标题之间。 */
    val tight = 4.dp

    /** 图标与相邻文字之间。 */
    val iconText = 6.dp
}
