package com.shinibourne.dutchman.ui.screens

import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.shinibourne.dutchman.ui.image.ScrollReset

/**
 * A grid state that is saved with the screen (so it survives a detail page) and scrolls back to the top only when [key]
 * differs from the one it was last used with, i.e. for a new search, not for a return.
 */
@Composable
internal fun rememberGridStateForKey(key: String): LazyGridState {
    val state = rememberLazyGridState()
    var seen by rememberSaveable { mutableStateOf(key) }
    LaunchedEffect(key) {
        if (ScrollReset.shouldReset(seen, key)) {
            seen = key
            state.scrollToItem(0)
        }
    }
    return state
}
