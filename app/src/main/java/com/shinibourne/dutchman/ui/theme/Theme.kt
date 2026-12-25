package com.shinibourne.dutchman.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val DutchmanColors = darkColorScheme(
    background = Background,
    onBackground = Parchment,
    surface = Surface,
    onSurface = Parchment,
    surfaceVariant = SurfaceVariant,
    onSurfaceVariant = Muted,
    surfaceTint = Gold,
    surfaceBright = Outline,
    surfaceDim = Background,
    surfaceContainerLowest = Background,
    surfaceContainerLow = Surface,
    surfaceContainer = Surface,
    surfaceContainerHigh = SurfaceVariant,
    surfaceContainerHighest = SurfaceVariant,
    outline = Outline,
    outlineVariant = OutlineVariant,
    primary = Gold,
    onPrimary = OnGold,
    primaryContainer = Outline,
    onPrimaryContainer = Gold,
    inversePrimary = OnGold,
    secondary = Red,
    onSecondary = OnRed,
    secondaryContainer = Outline,
    onSecondaryContainer = Gold,
    tertiary = DebridBlue,
    onTertiary = Background,
    tertiaryContainer = SurfaceVariant,
    onTertiaryContainer = DebridBlue,
    error = ErrorRed,
    onError = Background,
    errorContainer = SurfaceVariant,
    onErrorContainer = ErrorRed,
    inverseSurface = Parchment,
    inverseOnSurface = Background
)

/** Dark only: no light theme and no dynamic color. */
@Composable
fun DutchmanTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DutchmanColors, typography = DutchmanTypography, content = content)
}
