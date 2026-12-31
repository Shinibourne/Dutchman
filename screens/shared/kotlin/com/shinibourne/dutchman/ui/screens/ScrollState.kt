package com.shinibourne.dutchman.ui.screens

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import com.shinibourne.dutchman.ui.image.ScrollReset

/**
 * A grid state that is saved with the screen (so it survives a detail page) and scrolls back to the top only when [key]
 * differs from the one it was last used with, i.e. for a new search, not for a return.
 */
@Composable
internal fun rememberGridStateForKey(key: String): LazyGridState {
    val state = rememberSteadyGridState()
    var seen by rememberSaveable { mutableStateOf(key) }
    LaunchedEffect(key) {
        if (ScrollReset.shouldReset(seen, key)) {
            seen = key
            state.scrollToItem(0)
        }
    }
    return state
}

/**
 * A grid state that keeps the viewer's place when the window changes size. A grid only remembers the first title of its
 * top row, and with another number of columns that is another title: left alone, the page creeps up with every change.
 */
@Composable
internal fun rememberSteadyGridState(): LazyGridState {
    val state = rememberLazyGridState()
    LaunchedEffect(state) {
        var width = 0
        var place = state.place()
        snapshotFlow { state.layoutInfo.viewportSize.width to state.place() }.collect { (newWidth, newPlace) ->
            if (newWidth != width) {
                val changed = width != 0
                width = newWidth
                // The first size can come with a place already scrolled to.
                if (!changed) place = newPlace
                if (changed && place != TOP) {
                    // Not in the middle of the layout that brought the new size.
                    withFrameNanos {}
                    state.scrollToItem(place.first, place.second)
                }
            } else if (newPlace.second != place.second || !state.isInTopRow(place.first)) {
                // Not just the same row starting with another title: the viewer scrolled.
                place = newPlace
            }
        }
    }
    return state
}

private val TOP = 0 to 0

private fun LazyGridState.place(): Pair<Int, Int> = firstVisibleItemIndex to firstVisibleItemScrollOffset

private fun LazyGridState.isInTopRow(index: Int): Boolean {
    val items = layoutInfo.visibleItemsInfo
    val top = items.firstOrNull { it.index == firstVisibleItemIndex } ?: return false
    return items.any { it.index == index && it.row == top.row }
}
