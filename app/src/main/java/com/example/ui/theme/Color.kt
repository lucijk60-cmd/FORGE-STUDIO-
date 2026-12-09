package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// Biophilic Deep Canopy Dark Palette (Earth Tones & Greens)
val StudioVoid = Color(0xFF08110C)
val StudioCanvas = Color(0xFF0D1912)
val StudioSurface = Color(0xFF13231B)
val StudioSurfaceElevated = Color(0xFF1A2F24)
val StudioSurfaceHighlight = Color(0xFF233D30)
val StudioBorder = Color(0xFF2C493A)

val SageLeafPrimary = Color(0xFF74C69D)
val SageLeafContainer = Color(0xFF1B4332)
val SageLeafOnContainer = Color(0xFFD8F3DC)

val MossSecondary = Color(0xFF52B788)
val MossContainer = Color(0xFF163829)
val MossOnContainer = Color(0xFFB7E4C7)

val TerracottaTertiary = Color(0xFFDDA15E)
val TerracottaContainer = Color(0xFF4A2E14)
val TerracottaOnContainer = Color(0xFFFAE1C3)

val ClayError = Color(0xFFE06D53)
val ClayContainer = Color(0xFF4C1B12)
val ClayOnContainer = Color(0xFFFFDAD2)

val TextPrimary = Color(0xFFF4F1EA)
val TextSecondary = Color(0xFFB7C4B8)
val TextMuted = Color(0xFF7D9183)

// Biophilic Raw Linen Light Palette (Earth Tones & Greens)
val LightCanvas = Color(0xFFF7F4EC)
val LightSurface = Color(0xFFFCFBF7)
val LightSurfaceElevated = Color(0xFFEDE5D5)
val LightCodeBackground = Color(0xFFF2EDE0)
val LightBorder = Color(0xFFD5CCB9)

val LightForestPrimary = Color(0xFF1B4332)
val LightMossSecondary = Color(0xFF2D6A4F)
val LightTerracottaTertiary = Color(0xFFBC6C25)
val LightClayError = Color(0xFFBA3B2E)
val LightTextPrimary = Color(0xFF231F1A)
val LightTextSecondary = Color(0xFF554F45)
val LightTextMuted = Color(0xFF7A7366)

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
    accent = SageLeafPrimary,
    success = MossSecondary,
    warning = TerracottaTertiary,
    danger = ClayError,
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
    accent = LightForestPrimary,
    success = LightMossSecondary,
    warning = LightTerracottaTertiary,
    danger = LightClayError,
    textPrimary = LightTextPrimary,
    textSecondary = LightTextSecondary,
    textMuted = LightTextMuted
)

val LocalStudioColors = staticCompositionLocalOf { DarkStudioSemanticColors }
