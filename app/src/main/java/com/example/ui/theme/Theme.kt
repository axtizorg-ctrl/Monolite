package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val MonoliteDarkColorScheme = darkColorScheme(
    primary = PureLumen,
    onPrimary = ObsidianVoid,
    primaryContainer = ObsidianElevated,
    onPrimaryContainer = PureLumen,
    secondary = SilverText,
    onSecondary = ObsidianVoid,
    secondaryContainer = ObsidianCard,
    onSecondaryContainer = SoftLumen,
    tertiary = MutedAsh,
    onTertiary = PureLumen,
    background = ObsidianVoid,
    onBackground = PureLumen,
    surface = ObsidianSurface,
    onSurface = PureLumen,
    surfaceVariant = ObsidianCard,
    onSurfaceVariant = SilverText,
    outline = ObsidianBorder,
    outlineVariant = ObsidianBorderSubtle
)

val MonoliteShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

@Composable
fun MonoliteTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = MonoliteDarkColorScheme,
        typography = MonoliteTypography,
        shapes = MonoliteShapes,
        content = content
    )
}
