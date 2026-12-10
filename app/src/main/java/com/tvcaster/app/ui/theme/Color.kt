package com.tvcaster.app.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// Master plan dark palette
val DarkBackground = Color(0xFF0E1116)
val DarkSurface = Color(0xFF171C24)
val DarkSurfaceHigh = Color(0xFF212835)
val DarkTextPrimary = Color(0xFFE6EAF0)
val DarkTextSecondary = Color(0xFF8B94A3)

// Light palette derived from master plan accents for system light mode
val LightBackground = Color(0xFFF5F7FA)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceHigh = Color(0xFFE7ECF4)
val LightTextPrimary = Color(0xFF12161F)
val LightTextSecondary = Color(0xFF5A6577)

// Shared semantic accents
val GlowAmber = Color(0xFFFFB020)
val GlowAmberContainer = Color(0xFF3A2808)
val CastCyan = Color(0xFF2DD4FF)
val DrmRed = Color(0xFFFF4D4F)
val SuccessGreen = Color(0xFF3DDC84)

@Immutable
data class TVCasterColors(
    val background: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val glowAmber: Color,
    val castCyan: Color,
    val drmRed: Color,
    val successGreen: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val isDark: Boolean
)

val DarkTVCasterColors = TVCasterColors(
    background = DarkBackground,
    surface = DarkSurface,
    surfaceHigh = DarkSurfaceHigh,
    glowAmber = GlowAmber,
    castCyan = CastCyan,
    drmRed = DrmRed,
    successGreen = SuccessGreen,
    textPrimary = DarkTextPrimary,
    textSecondary = DarkTextSecondary,
    isDark = true
)

val LightTVCasterColors = TVCasterColors(
    background = LightBackground,
    surface = LightSurface,
    surfaceHigh = LightSurfaceHigh,
    glowAmber = GlowAmber,
    castCyan = CastCyan,
    drmRed = DrmRed,
    successGreen = SuccessGreen,
    textPrimary = LightTextPrimary,
    textSecondary = LightTextSecondary,
    isDark = false
)
