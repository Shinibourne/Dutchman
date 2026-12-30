package com.shinibourne.dutchman.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class SteadyGridTest {
    private fun firstTitles(steady: Boolean, startAt: Int, vararg widths: Int): List<Int> {
        lateinit var state: LazyGridState
        val scene = ImageComposeScene(widths.first(), 500) {
            state = if (steady) rememberSteadyGridState() else androidx.compose.foundation.lazy.grid.rememberLazyGridState()
            LaunchedEffect(Unit) { state.scrollToItem(startAt) }
            LazyVerticalGrid(GridCells.Adaptive(100.dp), Modifier.fillMaxSize(), state) {
                items(300) { Box(Modifier.height(150.dp)) }
            }
        }
        var time = 0L
        fun settle() = repeat(6) { scene.render(time); time += 16_000_000 }
        try {
            settle()
            return widths.map { width ->
                scene.constraints = Constraints.fixed(width, 500)
                settle()
                state.firstVisibleItemIndex
            }
        } finally {
            scene.close()
        }
    }

    @Test fun theSameSizeShowsTheSamePlaceAgain() {
        val places = firstTitles(true, 60, 1200, 700, 1100, 500, 900, 1200)
        assertEquals(places.toString(), places.first(), places.last())
    }

    /** What it is for: if this fails, Compose has learned to do it by itself. */
    @Test fun aPlainGridCreepsUp() {
        val places = firstTitles(false, 60, 1200, 700, 1100, 500, 900, 1200)
        assert(places.last() < places.first()) { places.toString() }
    }

    @Test fun theTopStaysTheTop() = assertEquals(listOf(0, 0, 0), firstTitles(true, 0, 1200, 700, 1200))
}
