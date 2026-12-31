package com.shinibourne.dutchman.desktop

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.awt.Rectangle

class MiniPlaceTest {
    @Test
    fun `widescreen goes in the bottom right corner`() {
        val place = MiniPlace.of(Rectangle(0, 0, 1920, 1040), 16f / 9f, 0, 30)
        assertEquals(Rectangle(1920 - 480 - 24, 1040 - 300 - 24, 480, 300), place)
    }

    @Test
    fun `a second screen keeps its own corner`() {
        val place = MiniPlace.of(Rectangle(1920, 0, 1280, 1000), 16f / 9f, 0, 0)
        assertEquals(1920 + 1280 - 480 - 24, place.x)
    }

    @Test
    fun `it never leaves a small screen`() {
        val free = Rectangle(0, 0, 400, 200)
        assertTrue(free.contains(MiniPlace.of(free, 4f / 3f, 0, 30)))
    }
}
