package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

enum class ThemeMode {
    DARK,
    LIGHT,
    SYSTEM
}

private val DarkCinemaColorScheme = darkColorScheme(
    primary = CinemaAmber,
    onPrimary = OnCinemaAmber,
    primaryContainer = CinemaAmberDim,
    onPrimaryContainer = CinemaAmberBright,
    secondary = ElectricCyan,
    onSecondary = OnElectricCyan,
    secondaryContainer = ElectricCyanDim,
    onSecondaryContainer = ElectricCyan,
    tertiary = OverlayViolet,
    onTertiary = OnOverlayViolet,
    tertiaryContainer = OverlayVioletDim,
    onTertiaryContainer = OverlayViolet,
    background = ObsidianCanvas,
    onBackground = InkPrimaryDark,
    surface = StudioSlate,
    onSurface = InkPrimaryDark,
    surfaceVariant = ElevatedInspector,
    onSurfaceVariant = InkSecondaryDark,
    surfaceContainerLowest = ObsidianCanvas,
    surfaceContainerLow = TimelineLaneBg,
    surfaceContainer = StudioSlate,
    surfaceContainerHigh = ElevatedInspector,
    surfaceContainerHighest = Color(0xFF252A38),
    outline = HairlineBorder,
    outlineVariant = SubtleBorder,
    error = StudioCrimson,
    onError = Color.White,
)

private val LightStudioColorScheme = lightColorScheme(
    primary = BurntAmber,
    onPrimary = Color.White,
    primaryContainer = BurntAmberContainer,
    onPrimaryContainer = Color(0xFF451A03),
    secondary = DeepCyan,
    onSecondary = Color.White,
    secondaryContainer = DeepCyanContainer,
    onSecondaryContainer = Color(0xFF0C4A6E),
    tertiary = DeepViolet,
    onTertiary = Color.White,
    tertiaryContainer = DeepVioletContainer,
    onTertiaryContainer = Color(0xFF3B0764),
    background = AlabasterCanvas,
    onBackground = InkPrimaryLight,
    surface = StudioWhite,
    onSurface = InkPrimaryLight,
    surfaceVariant = ElevatedLightSurface,
    onSurfaceVariant = InkSecondaryLight,
    surfaceContainerLowest = StudioWhite,
    surfaceContainerLow = AlabasterCanvas,
    surfaceContainer = ElevatedLightSurface,
    surfaceContainerHigh = Color(0xFFE6E3DA),
    surfaceContainerHighest = Color(0xFFDDD9CE),
    outline = LightBorder,
    outlineVariant = Color(0xFFE7E5DC),
    error = Color(0xFFDC2626),
    onError = Color.White,
)

val StudioShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

@Composable
fun OpenReelTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val useDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colorScheme = if (useDark) DarkCinemaColorScheme else LightStudioColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = StudioShapes,
        content = content
    )
}
