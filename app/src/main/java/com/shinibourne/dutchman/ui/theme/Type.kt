package com.shinibourne.dutchman.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.shinibourne.dutchman.R

/** Logo only. */
val BrandFont = FontFamily(Font(R.font.pirata_one_regular))

private val SpaceGrotesk = FontFamily(
    Font(R.font.space_grotesk_medium, FontWeight.Medium),
    Font(R.font.space_grotesk_bold, FontWeight.Bold)
)

private val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold)
)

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
