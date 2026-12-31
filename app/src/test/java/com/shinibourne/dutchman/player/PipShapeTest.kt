package com.shinibourne.dutchman.player

import com.shinibourne.dutchman.ui.player.PipShape
import org.junit.Assert.assertEquals
import org.junit.Test

class PipShapeTest {
    @Test
    fun `the window has the shape of the video`() {
        assertEquals(4f / 3f, PipShape.of(4f / 3f), 0.001f)
        assertEquals(2.35f, PipShape.of(2.35f), 0.001f)
    }

    @Test
    fun `an unknown shape is widescreen`() {
        for (unknown in listOf(null, 0f, -1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertEquals(16f / 9f, PipShape.of(unknown), 0.001f)
        }
    }

    @Test
    fun `Android refuses anything wider or taller than its limits`() {
        assertEquals(2.38f, PipShape.of(2.76f), 0.001f)
        assertEquals(1f / 2.38f, PipShape.of(0.3f), 0.001f)
    }
}
