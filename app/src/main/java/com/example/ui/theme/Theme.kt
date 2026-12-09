package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val ForgeDarkColorScheme = darkColorScheme(
    primary = SageLeafPrimary,
    onPrimary = StudioVoid,
    primaryContainer = SageLeafContainer,
    onPrimaryContainer = SageLeafOnContainer,
    secondary = MossSecondary,
    onSecondary = StudioVoid,
    secondaryContainer = MossContainer,
    onSecondaryContainer = MossOnContainer,
    tertiary = TerracottaTertiary,
    onTertiary = StudioVoid,
    tertiaryContainer = TerracottaContainer,
    onTertiaryContainer = TerracottaOnContainer,
    error = ClayError,
    onError = Color.White,
    errorContainer = ClayContainer,
    onErrorContainer = ClayOnContainer,
    background = StudioCanvas,
    onBackground = TextPrimary,
    surface = StudioSurface,
    onSurface = TextPrimary,
    surfaceVariant = StudioSurfaceElevated,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = StudioVoid,
    surfaceContainerLow = StudioSurface,
    surfaceContainer = StudioSurfaceElevated,
    surfaceContainerHigh = StudioSurfaceHighlight,
    outline = StudioBorder,
    outlineVariant = Color(0xFF21362B)
)

private val ForgeLightColorScheme = lightColorScheme(
    primary = LightForestPrimary,
    onPrimary = Color(0xFFF7F4EC),
    primaryContainer = Color(0xFFD8F3DC),
    onPrimaryContainer = Color(0xFF0B2419),
    secondary = LightMossSecondary,
    onSecondary = Color(0xFFFCFBF7),
    secondaryContainer = Color(0xFFCBEAD8),
    onSecondaryContainer = Color(0xFF123324),
    tertiary = LightTerracottaTertiary,
    onTertiary = Color(0xFFFCFBF7),
    tertiaryContainer = Color(0xFFF9E4CC),
    onTertiaryContainer = Color(0xFF5A2F08),
    error = LightClayError,
    onError = Color.White,
    errorContainer = Color(0xFFFCE2DF),
    onErrorContainer = Color(0xFF661811),
    background = LightCanvas,
    onBackground = LightTextPrimary,
    surface = LightSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightSurfaceElevated,
    onSurfaceVariant = LightTextSecondary,
    surfaceContainerLowest = LightSurface,
    surfaceContainerLow = LightCanvas,
    surfaceContainer = LightSurfaceElevated,
    surfaceContainerHigh = Color(0xFFE4DAC7),
    outline = LightBorder,
    outlineVariant = Color(0xFFE3DAC7)
)

val ForgeShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun ForgeStudioTheme(
    themeMode: StudioThemeMode = StudioThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        StudioThemeMode.DARK -> true
        StudioThemeMode.LIGHT -> false
        StudioThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colorScheme = if (useDark) ForgeDarkColorScheme else ForgeLightColorScheme
    val semanticColors = if (useDark) DarkStudioSemanticColors else LightStudioSemanticColors

    CompositionLocalProvider(LocalStudioColors provides semanticColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = ForgeTypography,
            shapes = ForgeShapes,
            content = content
        )
    }
}
