package com.duallink.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/**
 * DualLink 主题。
 *
 * - 配色：API 31+ 走 Material You 动态取色；低版本与关闭动态取色时用 [LightColorScheme] /
 *   [DarkColorScheme] 静态兜底（方案 §6.2）。
 * - 动效：挂 Expressive 主题与 [MotionScheme.expressive]，全局动效统一从
 *   `MaterialTheme.motionScheme` 取 spec（方案 §6.1）。
 * - ⚠️ 必须显式传 colorScheme：`MaterialExpressiveTheme` 的 colorScheme 为 null 时会落到
 *   `expressiveLightColorScheme()`，深色模式会直接丢掉。
 *
 * 签名保持不变，调用方（MainActivity / 预览）无需改动。
 */
@Composable
fun DualLinkTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // Dynamic color is available on Android 12+
    dynamicColor: Boolean = true,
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

    MaterialExpressiveTheme(
        colorScheme = colorScheme,
        motionScheme = MotionScheme.expressive(),
        typography = Typography,
        content = content,
    )
}
