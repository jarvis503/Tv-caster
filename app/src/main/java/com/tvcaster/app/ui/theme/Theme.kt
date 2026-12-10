package com.tvcaster.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

enum class ThemeMode(val label: String) {
    DARK("Dark"),
    LIGHT("Light"),
    SYSTEM("Follow system")
}

private val DarkColorScheme = darkColorScheme(
    primary = GlowAmber,
    onPrimary = Color(0xFF1A1200),
    primaryContainer = GlowAmberContainer,
    onPrimaryContainer = GlowAmber,
    secondary = CastCyan,
    onSecondary = Color(0xFF001F29),
    background = DarkBackground,
    onBackground = DarkTextPrimary,
    surface = DarkSurface,
    onSurface = DarkTextPrimary,
    surfaceVariant = DarkSurfaceHigh,
    onSurfaceVariant = DarkTextSecondary,
    error = DrmRed,
    onError = Color.White,
    outline = Color(0xFF2D3646)
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFFD48800),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE7B8),
    onPrimaryContainer = Color(0xFF3A2400),
    secondary = Color(0xFF0092B8),
    onSecondary = Color.White,
    background = LightBackground,
    onBackground = LightTextPrimary,
    surface = LightSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightSurfaceHigh,
    onSurfaceVariant = LightTextSecondary,
    error = DrmRed,
    onError = Color.White,
    outline = Color(0xFFD0D7E2)
)

val LocalTVCasterColors = staticCompositionLocalOf { DarkTVCasterColors }

object TVCasterThemeTokens {
    val colors: TVCasterColors
        @Composable
        @ReadOnlyComposable
        get() = LocalTVCasterColors.current
}

@Composable
fun TVCasterTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val customColors = if (useDark) DarkTVCasterColors else LightTVCasterColors
    val colorScheme = if (useDark) DarkColorScheme else LightColorScheme

    CompositionLocalProvider(LocalTVCasterColors provides customColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = TVCasterTypography,
            shapes = TVCasterShapes,
            content = content
        )
    }
}
