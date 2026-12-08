package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Dark Slate Precision Palette
val StudioVoid = Color(0xFF070A12)
val StudioCanvas = Color(0xFF0B101B)
val StudioSurface = Color(0xFF121826)
val StudioSurfaceElevated = Color(0xFF182032)
val StudioSurfaceHighlight = Color(0xFF202B40)
val StudioBorder = Color(0xFF273449)

val CyanPrimary = Color(0xFF22D3EE)
val CyanContainer = Color(0xFF0B3545)
val CyanOnContainer = Color(0xFFA5F3FC)

val EmeraldSecondary = Color(0xFF10B981)
val EmeraldContainer = Color(0xFF064E3B)
val EmeraldOnContainer = Color(0xFFA7F3D0)

val AmberTertiary = Color(0xFFF59E0B)
val AmberContainer = Color(0xFF451A03)
val AmberOnContainer = Color(0xFFFDE68A)

val CrimsonError = Color(0xFFF43F5E)
val CrimsonContainer = Color(0xFF4C0519)
val CrimsonOnContainer = Color(0xFFFECDD3)

val TextPrimary = Color(0xFFF1F5F9)
val TextSecondary = Color(0xFF94A3B8)
val TextMuted = Color(0xFF64748B)

// Daylight Precision Light Palette
val LightCanvas = Color(0xFFF8FAFC)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceElevated = Color(0xFFF1F5F9)
val LightCodeBackground = Color(0xFFF3F6FA)
val LightBorder = Color(0xFFD5DEE8)

val LightCyanPrimary = Color(0xFF0E7490)
val LightEmeraldSecondary = Color(0xFF047857)
val LightAmberTertiary = Color(0xFFB45309)
val LightCrimsonError = Color(0xFFBE123C)
val LightTextPrimary = Color(0xFF0F172A)
val LightTextSecondary = Color(0xFF475569)
val LightTextMuted = Color(0xFF64748B)

@Immutable
data class StudioSemanticColors(
    val isDark: Boolean,
    val canvas: Color,
    val surface: Color,
    val surfaceElevated: Color,
    val codeBackground: Color,
    val border: Color,
    val accent: Color,
    val success: Color,
    val warning: Color,
    val danger: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color
)

val DarkStudioSemanticColors = StudioSemanticColors(
    isDark = true,
    canvas = StudioCanvas,
    surface = StudioSurface,
    surfaceElevated = StudioSurfaceElevated,
    codeBackground = StudioVoid,
    border = StudioBorder,
    accent = CyanPrimary,
    success = EmeraldSecondary,
    warning = AmberTertiary,
    danger = CrimsonError,
    textPrimary = TextPrimary,
    textSecondary = TextSecondary,
    textMuted = TextMuted
)

val LightStudioSemanticColors = StudioSemanticColors(
    isDark = false,
    canvas = LightCanvas,
    surface = LightSurface,
    surfaceElevated = LightSurfaceElevated,
    codeBackground = LightCodeBackground,
    border = LightBorder,
    accent = LightCyanPrimary,
    success = LightEmeraldSecondary,
    warning = LightAmberTertiary,
    danger = LightCrimsonError,
    textPrimary = LightTextPrimary,
    textSecondary = LightTextSecondary,
    textMuted = LightTextMuted
)

val LocalStudioColors = staticCompositionLocalOf { DarkStudioSemanticColors }
