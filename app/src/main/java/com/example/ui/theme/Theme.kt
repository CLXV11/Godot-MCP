package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val GodotMcpDarkColorScheme = darkColorScheme(
    primary = AccentIndigo,
    onPrimary = TextPrimary,
    primaryContainer = AccentIndigoMuted,
    onPrimaryContainer = TextPrimary,
    secondary = StatusOnline,
    onSecondary = TextPrimary,
    secondaryContainer = StatusOnlineBg,
    onSecondaryContainer = TextPrimary,
    tertiary = AccentThinking,
    onTertiary = BgCanvas,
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
    onError = TextPrimary,
    errorContainer = StatusErrorBg,
    onErrorContainer = TextPrimary
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(14.dp),
    extraLarge = RoundedCornerShape(20.dp)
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
