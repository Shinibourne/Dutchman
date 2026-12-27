package com.shinibourne.dutchman.presentation

import com.shinibourne.dutchman.data.model.TmdbEpisodeDto
import com.shinibourne.dutchman.presentation.state.EpisodeList
import com.shinibourne.dutchman.presentation.state.EpisodeList.Upcoming
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeListTest {
    private val today = "2026-12-27"

    @Test fun nameOnlyWhenItSaysMore() {
        assertNull(EpisodeList.name(4, "Episode 4"))
        assertNull(EpisodeList.name(4, " episode 4 "))
        assertNull(EpisodeList.name(4, ""))
        assertNull(EpisodeList.name(4, null))
        assertEquals("Episode 5", EpisodeList.name(4, "Episode 5"))
        assertEquals("The Pit", EpisodeList.name(41, "The Pit"))
    }

    @Test fun upcomingByDate() {
        fun on(date: String?) = EpisodeList.upcoming(TmdbEpisodeDto(1, "The Pit", airDate = date), false, today)
        assertEquals(Upcoming.On("2027-01-05"), on("2027-01-05"))
        assertNull(on(today))
        assertNull(on("2013-11-18"))
        assertNull(on(null))
    }

    @Test fun nothingKnownCountsOnlyInTheNewestSeason() {
        val bare = TmdbEpisodeDto(1, "Episode 1", airDate = "")
        assertEquals(Upcoming.NoDate, EpisodeList.upcoming(bare, true, today))
        assertNull(EpisodeList.upcoming(bare, false, today))
        assertNull(EpisodeList.upcoming(bare.copy(runtime = 15), true, today))
        assertNull(EpisodeList.upcoming(bare.copy(stillPath = "/a.jpg"), true, today))
    }

    @Test fun gridForLongListsWithoutPictures() {
        assertTrue(EpisodeList.asGrid((1..50).toList(), emptySet()))
        assertTrue(EpisodeList.asGrid((1..50).toList(), (1..24).toSet()))
        assertFalse(EpisodeList.asGrid((1..50).toList(), (1..25).toSet()))
        assertFalse(EpisodeList.asGrid((1..12).toList(), emptySet()))
    }
}
