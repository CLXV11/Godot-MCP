package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val GodotMcpDarkColorScheme = darkColorScheme(
    primary = AccentIndigo,
    onPrimary = TextOnBlue,
    primaryContainer = AccentIndigoMuted,
    onPrimaryContainer = TextPrimary,
    secondary = StatusOnline,
    onSecondary = TextOnBlue,
    secondaryContainer = StatusOnlineBg,
    onSecondaryContainer = TextPrimary,
    tertiary = AccentThinking,
    onTertiary = TextOnBlue,
    tertiaryContainer = SurfaceThinkingBg,
    onTertiaryContainer = TextPrimary,
    background = BgCanvas,
    onBackground = TextPrimary,
    surface = SurfaceSidebar,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = BgCanvas,
    surfaceContainerLow = SurfaceSidebar,
    surfaceContainer = SurfaceCard,
    surfaceContainerHigh = SurfaceElevated,
    outline = BorderHairline,
    outlineVariant = BorderSubtle,
    error = StatusError,
    onError = TextOnBlue,
    errorContainer = StatusErrorBg,
    onErrorContainer = TextPrimary
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(26.dp)
)

@Composable
fun GodotMcpTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = GodotMcpDarkColorScheme,
        typography = AppTypography,
        shapes = AppShapes,
        content = content
    )
}
