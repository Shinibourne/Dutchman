package com.shinibourne.dutchman.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import com.shinibourne.dutchman.ui.image.TileSize

/** Phone or big screen, by the size of the app's window, so split screen counts too. */
object ScreenSize {
    private const val BIG_WIDTH_DP = 600

    /** Keeps phones on their side out: they are wide enough, but too low for the bigger layout. */
    private const val BIG_HEIGHT_DP = 480

    fun isBig(widthDp: Int, heightDp: Int): Boolean = widthDp >= BIG_WIDTH_DP && heightDp >= BIG_HEIGHT_DP
}

/** True on tablets, and anything else with that much room. */
@Composable
fun isBigScreen(): Boolean = LocalConfiguration.current.let { ScreenSize.isBig(it.screenWidthDp, it.screenHeightDp) }

@Composable
fun tileSize(): TileSize = if (isBigScreen()) TileSize.BIG else TileSize.PHONE
