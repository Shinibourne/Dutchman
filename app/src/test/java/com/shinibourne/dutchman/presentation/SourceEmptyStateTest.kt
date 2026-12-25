package com.shinibourne.dutchman.presentation

import com.shinibourne.dutchman.presentation.state.SourceEmptyState
import org.junit.Assert.assertEquals
import org.junit.Test

class SourceEmptyStateTest {
    private val today = "2026-12-04"

    private fun of(format: String, date: String?, status: String? = null, allFailed: Boolean = false) =
        SourceEmptyState.of(status, format, date, today, allFailed)

    @Test fun futureDate() {
        assertEquals(SourceEmptyState.NOT_RELEASED, of("MOVIE", "2027-01-15"))
        assertEquals(SourceEmptyState.NOT_RELEASED, of("TV", null, status = "NOT_YET_RELEASED"))
    }

    @Test fun movieReleased30DaysAgo() {
        assertEquals(SourceEmptyState.IN_CINEMAS, of("MOVIE", "2026-11-04"))
    }

    @Test fun movieReleased200DaysAgo() {
        assertEquals(SourceEmptyState.NO_SOURCES, of("MOVIE", "2026-05-18"))
    }

    @Test fun tvEpisode() {
        assertEquals(SourceEmptyState.NO_SOURCES, of("TV", "2026-11-04"))
        assertEquals(SourceEmptyState.NO_SOURCES, of("TV", null))
    }

    @Test fun allFailed() {
        assertEquals(SourceEmptyState.UNREACHABLE, of("MOVIE", "2027-01-15", allFailed = true))
    }
}
