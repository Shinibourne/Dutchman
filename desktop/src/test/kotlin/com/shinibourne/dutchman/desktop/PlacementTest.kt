package com.shinibourne.dutchman.desktop

import com.shinibourne.dutchman.ui.player.AspectMode
import org.junit.Assert.assertEquals
import org.junit.Test

class PlacementTest {
    @Test fun fitShowsTheWholePictureInTheMiddle() {
        assertEquals(Placement(0f, 140f, 1920f, 800f), Placement.of(1920f, 1080f, 1920f, 800f, AspectMode.FIT))
        assertEquals(Placement(240f, 0f, 1440f, 1080f), Placement.of(1920f, 1080f, 640f, 480f, AspectMode.FIT))
    }

    @Test fun zoomFillsTheWindowAndKeepsTheShape() {
        assertEquals(Placement(0f, -180f, 1920f, 1440f), Placement.of(1920f, 1080f, 640f, 480f, AspectMode.ZOOM))
    }

    @Test fun fillStretches() {
        assertEquals(Placement(0f, 0f, 1920f, 1080f), Placement.of(1920f, 1080f, 640f, 480f, AspectMode.FILL))
    }

    @Test fun anUnknownSizeTakesTheWindow() {
        assertEquals(Placement(0f, 0f, 800f, 600f), Placement.of(800f, 600f, 0f, 0f, AspectMode.FIT))
    }
}
