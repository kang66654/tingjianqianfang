package com.tjqf.guide.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Blue,
    onPrimary = SurfaceWhite,
    primaryContainer = Color(0xFFE8EFFF),
    onPrimaryContainer = BlueDeep,
    secondary = Blue2,
    onSecondary = SurfaceWhite,
    tertiary = Green,
    onTertiary = SurfaceWhite,
    background = Bg,
    onBackground = Ink,
    surface = SurfaceWhite,
    onSurface = Ink,
    surfaceVariant = Surface2,
    onSurfaceVariant = Text2,
    outline = Line2,
    outlineVariant = Line,
    error = Red,
    onError = SurfaceWhite
)

@Composable
fun TingJianQianFangTheme(content: @Composable () -> Unit) {
    // 原型为固定浅色主题，不跟随系统深色，也不启用动态取色
    MaterialTheme(
        colorScheme = LightColors,
        typography = Typography,
        content = content
    )
}
