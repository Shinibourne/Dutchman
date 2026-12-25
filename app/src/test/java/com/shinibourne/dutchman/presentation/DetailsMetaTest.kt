package com.shinibourne.dutchman.presentation

import com.shinibourne.dutchman.data.playback.ResumeEntry
import com.shinibourne.dutchman.presentation.state.DetailsMeta
import com.shinibourne.dutchman.presentation.state.TvResume
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DetailsMetaTest {
    @Test fun year() {
        assertEquals("2023", DetailsMeta.year("2023-04-01"))
        assertNull(DetailsMeta.year(""))
        assertNull(DetailsMeta.year(null))
    }

    @Test fun runtime() {
        assertEquals("1h 52m", DetailsMeta.runtime(112))
        assertEquals("48m", DetailsMeta.runtime(48))
        assertEquals("2h", DetailsMeta.runtime(120))
        assertNull(DetailsMeta.runtime(0))
        assertNull(DetailsMeta.runtime(null))
    }

    @Test fun seasons() {
        assertEquals("1 season", DetailsMeta.seasons(1))
        assertEquals("3 seasons", DetailsMeta.seasons(3))
        assertNull(DetailsMeta.seasons(0))
    }

    @Test fun ratingAndLine() {
        assertEquals("★ 8.4", DetailsMeta.rating(8.438))
        assertNull(DetailsMeta.rating(0.0))
        assertEquals("2023 · 3 seasons · Drama", DetailsMeta.line("2023-01-01", "3 seasons", "Drama"))
        assertEquals("Drama", DetailsMeta.line(null, null, "Drama"))
    }

    @Test fun tvResumePicksTheFurthestUnfinishedEpisodeOfThatShow() {
        fun entry(position: Long) = ResumeEntry(position, 100_000L, "hash", null)
        val episodes = TvResume.episodes(
            7,
            mapOf(
                "7:1:9" to entry(50_000L),
                "7:2:5" to entry(50_000L),
                "7:3:1" to entry(1_000L), // too early to resume
                "70:4:1" to entry(50_000L),
                "7" to entry(50_000L)
            )
        )
        assertEquals(setOf(1 to 9, 2 to 5), episodes.keys)
        assertEquals(2 to 5, TvResume.latest(episodes))
        assertNull(TvResume.latest(emptyMap()))
    }
}
