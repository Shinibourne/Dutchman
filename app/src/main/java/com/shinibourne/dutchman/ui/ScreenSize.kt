package com.shinibourne.dutchman.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import com.shinibourne.dutchman.ui.image.TileSize

/** Phone or big screen, by the size of the app's window, so split screen counts too. */
object ScreenSize {
    private const val BIG_WIDTH_DP = 600
    private const val TWO_PANE_WIDTH_DP = 900

    /** Keeps phones on their side out: they are wide enough, but too low for the bigger layout. */
    private const val BIG_HEIGHT_DP = 480

    fun isBig(widthDp: Int, heightDp: Int): Boolean = widthDp >= BIG_WIDTH_DP && heightDp >= BIG_HEIGHT_DP

    /** A phone on its side: wide, with little height to spend on menus. */
    fun isLow(widthDp: Int, heightDp: Int): Boolean = widthDp >= BIG_WIDTH_DP && heightDp < BIG_HEIGHT_DP

    /** Room for a title's details beside its episodes. */
    fun isTwoPane(widthDp: Int, heightDp: Int): Boolean = isBig(widthDp, heightDp) && widthDp >= TWO_PANE_WIDTH_DP
}

/** True on tablets, and anything else with that much room. */
@Composable
fun isBigScreen(): Boolean = LocalConfiguration.current.let { ScreenSize.isBig(it.screenWidthDp, it.screenHeightDp) }

@Composable
fun tileSize(): TileSize = if (isBigScreen()) TileSize.BIG else TileSize.PHONE

@Composable
fun isLowScreen(): Boolean = LocalConfiguration.current.let { ScreenSize.isLow(it.screenWidthDp, it.screenHeightDp) }

@Composable
fun isTwoPane(): Boolean = LocalConfiguration.current.let { ScreenSize.isTwoPane(it.screenWidthDp, it.screenHeightDp) }
