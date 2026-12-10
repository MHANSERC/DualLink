package com.duallink.app.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

val Purple80 = Color(0xFFD0BCFF)
val PurpleGrey80 = Color(0xFFCCC2DC)
val Pink80 = Color(0xFFEFB8C8)

val Purple40 = Color(0xFF6650a4)
val PurpleGrey40 = Color(0xFF625b71)
val Pink40 = Color(0xFF7D5260)

// ============================================================
// 静态兜底配色（API 26–30，或动态取色关闭时生效）
//
// 设计依据：Google「AI 时代视觉识别」的 hue-shift —— 提亮时向相邻色相偏移
// （蓝→电光青、红→暖粉），而不是沿线性曲线插值，避免浅色发灰、渐变发泥。
// 主色取电光青、辅色取暖粉；surface / error 族沿用 M3 默认的近中性灰，
// 文字对比度交给库把关，不手写 surface 族。
// 旧的 Purple* 常量保留未删（模板遗留，动态取色路径不再使用）。
// ============================================================

private val CyanPrimaryLight = Color(0xFF006874)
private val OnCyanPrimaryLight = Color(0xFFFFFFFF)
private val CyanPrimaryContainerLight = Color(0xFF9EEFFF)
private val OnCyanPrimaryContainerLight = Color(0xFF001F24)
private val CyanSecondaryLight = Color(0xFF4A6367)
private val OnCyanSecondaryLight = Color(0xFFFFFFFF)
private val CyanSecondaryContainerLight = Color(0xFFCCE8EC)
private val OnCyanSecondaryContainerLight = Color(0xFF051F23)
private val PinkTertiaryLight = Color(0xFF8B4A62)
private val OnPinkTertiaryLight = Color(0xFFFFFFFF)
private val PinkTertiaryContainerLight = Color(0xFFFFD9E2)
private val OnPinkTertiaryContainerLight = Color(0xFF39071F)

private val CyanPrimaryDark = Color(0xFF4FD8EB)
private val OnCyanPrimaryDark = Color(0xFF00363D)
private val CyanPrimaryContainerDark = Color(0xFF004F58)
private val OnCyanPrimaryContainerDark = Color(0xFF9EEFFF)
private val CyanSecondaryDark = Color(0xFFB1CBD0)
private val OnCyanSecondaryDark = Color(0xFF1C3438)
private val CyanSecondaryContainerDark = Color(0xFF334B4F)
private val OnCyanSecondaryContainerDark = Color(0xFFCCE8EC)
private val PinkTertiaryDark = Color(0xFFFFB1C8)
private val OnPinkTertiaryDark = Color(0xFF541D33)
private val PinkTertiaryContainerDark = Color(0xFF6F3349)
private val OnPinkTertiaryContainerDark = Color(0xFFFFD9E2)

/** 浅色静态兜底：只覆盖三组强调色，surface / error 族用库默认值。 */
val LightColorScheme = lightColorScheme(
    primary = CyanPrimaryLight,
    onPrimary = OnCyanPrimaryLight,
    primaryContainer = CyanPrimaryContainerLight,
    onPrimaryContainer = OnCyanPrimaryContainerLight,
    secondary = CyanSecondaryLight,
    onSecondary = OnCyanSecondaryLight,
    secondaryContainer = CyanSecondaryContainerLight,
    onSecondaryContainer = OnCyanSecondaryContainerLight,
    tertiary = PinkTertiaryLight,
    onTertiary = OnPinkTertiaryLight,
    tertiaryContainer = PinkTertiaryContainerLight,
    onTertiaryContainer = OnPinkTertiaryContainerLight,
)

/** 深色静态兜底。 */
val DarkColorScheme = darkColorScheme(
    primary = CyanPrimaryDark,
    onPrimary = OnCyanPrimaryDark,
    primaryContainer = CyanPrimaryContainerDark,
    onPrimaryContainer = OnCyanPrimaryContainerDark,
    secondary = CyanSecondaryDark,
    onSecondary = OnCyanSecondaryDark,
    secondaryContainer = CyanSecondaryContainerDark,
    onSecondaryContainer = OnCyanSecondaryContainerDark,
    tertiary = PinkTertiaryDark,
    onTertiary = OnPinkTertiaryDark,
    tertiaryContainer = PinkTertiaryContainerDark,
    onTertiaryContainer = OnPinkTertiaryContainerDark,
)