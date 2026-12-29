package com.shinibourne.dutchman.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle

private val Default = Typography()

private fun TextStyle.heading() = copy(fontFamily = SpaceGrotesk)
private fun TextStyle.text() = copy(fontFamily = Inter)

val DutchmanTypography = Typography(
    displayLarge = Default.displayLarge.heading(),
    displayMedium = Default.displayMedium.heading(),
    displaySmall = Default.displaySmall.heading(),
    headlineLarge = Default.headlineLarge.heading(),
    headlineMedium = Default.headlineMedium.heading(),
    headlineSmall = Default.headlineSmall.heading(),
    titleLarge = Default.titleLarge.heading(),
    titleMedium = Default.titleMedium.heading(),
    titleSmall = Default.titleSmall.heading(),
    bodyLarge = Default.bodyLarge.text(),
    bodyMedium = Default.bodyMedium.text(),
    bodySmall = Default.bodySmall.text(),
    labelLarge = Default.labelLarge.text(),
    labelMedium = Default.labelMedium.text(),
    labelSmall = Default.labelSmall.text()
)
