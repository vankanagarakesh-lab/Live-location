package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val LiveLocateDarkColorScheme = darkColorScheme(
    primary = CyanPrimary,
    onPrimary = OnCyanDark,
    primaryContainer = CyanDeep,
    onPrimaryContainer = TextPrimary,
    secondary = BlueAccent,
    onSecondary = TextPrimary,
    secondaryContainer = NavySurfaceElevated,
    onSecondaryContainer = TextPrimary,
    tertiary = LiveGreen,
    onTertiary = OnCyanDark,
    tertiaryContainer = LiveGreenContainer,
    onTertiaryContainer = LiveGreen,
    error = OfflineRed,
    onError = TextPrimary,
    errorContainer = OfflineRedContainer,
    onErrorContainer = OfflineRed,
    background = NavyBackground,
    onBackground = TextPrimary,
    surface = NavySurface,
    onSurface = TextPrimary,
    surfaceVariant = NavySurfaceElevated,
    onSurfaceVariant = TextSecondary,
    surfaceContainerLowest = NavyBackground,
    surfaceContainerLow = NavySurface,
    surfaceContainer = NavySurfaceElevated,
    surfaceContainerHigh = NavySurfaceHighest,
    outline = GlassBorder,
    outlineVariant = SubtleBorder
)

val LiveLocateShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

@Composable
fun LiveLocateTheme(
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = LiveLocateDarkColorScheme,
        typography = LiveLocateTypography,
        shapes = LiveLocateShapes,
        content = content
    )
}
