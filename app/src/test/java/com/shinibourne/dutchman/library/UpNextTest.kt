package com.shinibourne.dutchman.library

import com.shinibourne.dutchman.data.library.HistoryEntry
import com.shinibourne.dutchman.data.library.LibraryCodec
import com.shinibourne.dutchman.data.library.LibraryKind
import com.shinibourne.dutchman.data.library.LibraryLogic
import com.shinibourne.dutchman.data.playback.EpisodeGuide
import com.shinibourne.dutchman.data.playback.SeasonSize
import com.shinibourne.dutchman.data.playback.ResumePolicy.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpNextTest {
    private val tvGuide = EpisodeGuide.Tv(listOf(SeasonSize(0, 3), SeasonSize(1, 10), SeasonSize(2, 8)))
    private val animeGuide = EpisodeGuide.Anime(24)

    private fun entry(
        id: Int,
        at: Long,
        kind: LibraryKind = LibraryKind.TV,
        season: Int? = 1,
        episode: Int? = 5,
        position: Long = 1_400_000,
        duration: Long = 1_440_000
    ) = HistoryEntry(kind, id, "Title $id", "https://img/$id.jpg", season, episode, position, duration, at)

    @Test
    fun finishingAnEpisodeMovesTheShowToTheNextOneAtPositionZero() {
        val after = LibraryLogic.applyPlayback(
            listOf(entry(9, 100, episode = 4, position = 90_000)), Decision.CLEAR, entry(9, 200), tvGuide
        )
        val show = after.single()
        assertEquals(1, show.season)
        assertEquals(6, show.episode)
        assertEquals(0L, show.positionMs)
        assertEquals(-1L, show.durationMs)
        assertEquals(0f, show.progress)
        assertTrue(show.upNext)
        assertFalse(show.episodeFinished)
        assertEquals(200L, show.updatedAt)
    }

    @Test
    fun finishingASeasonMovesToTheNextSeasonsFirstEpisode() {
        val show = LibraryLogic.applyPlayback(emptyList(), Decision.CLEAR, entry(9, 200, episode = 10), tvGuide).single()
        assertEquals(2, show.season)
        assertEquals(1, show.episode)
        assertTrue(show.upNext)
    }

    @Test
    fun finishingTheFinalEpisodeDropsTheShow() {
        val before = listOf(entry(9, 100), entry(8, 90))
        val after = LibraryLogic.applyPlayback(before, Decision.CLEAR, entry(9, 200, season = 2, episode = 8), tvGuide)
        assertEquals(listOf(8), after.map { it.id })
    }

    @Test
    fun animeMovesOnUntilItsLastEpisode() {
        val candidate = entry(4, 200, LibraryKind.ANIME, season = null, episode = 12)
        val next = LibraryLogic.applyPlayback(emptyList(), Decision.CLEAR, candidate, animeGuide).single()
        assertNull(next.season)
        assertEquals(13, next.episode)
        assertTrue(next.upNext)
        val last = candidate.copy(episode = 24)
        assertTrue(LibraryLogic.applyPlayback(listOf(last), Decision.CLEAR, last, animeGuide).isEmpty())
    }

    @Test
    fun animeWithAnUnknownCountKeepsMovingOn() {
        val candidate = entry(4, 200, LibraryKind.ANIME, season = null, episode = 99)
        val next = LibraryLogic.applyPlayback(emptyList(), Decision.CLEAR, candidate, EpisodeGuide.Anime(null)).single()
        assertEquals(100, next.episode)
    }

    @Test
    fun withoutAGuideAFinishedEpisodeStaysAsFinished() {
        val show = LibraryLogic.applyPlayback(emptyList(), Decision.CLEAR, entry(9, 200)).single()
        assertEquals(5, show.episode)
        assertTrue(show.episodeFinished)
        assertFalse(show.upNext)
    }

    @Test
    fun aMovieIsStillRemovedAndSaveAndSkipAreUnchanged() {
        val movie = entry(1, 200, LibraryKind.MOVIE, season = null, episode = null)
        assertTrue(LibraryLogic.applyPlayback(listOf(movie), Decision.CLEAR, movie, tvGuide).isEmpty())
        val before = listOf(entry(9, 100))
        assertEquals(before, LibraryLogic.applyPlayback(before, Decision.SKIP, entry(9, 200), tvGuide))
        val saved = entry(9, 200, episode = 7, position = 120_000)
        assertEquals(saved, LibraryLogic.applyPlayback(before, Decision.SAVE, saved, tvGuide).single())
    }

    @Test
    fun startingTheUpNextEpisodeReplacesTheUpNextEntry() {
        val upNext = LibraryLogic.applyPlayback(emptyList(), Decision.CLEAR, entry(9, 200), tvGuide)
        val playing = entry(9, 300, episode = 6, position = 15_000)
        val after = LibraryLogic.applyPlayback(upNext, Decision.SAVE, playing, tvGuide).single()
        assertFalse(after.upNext)
        assertEquals(15_000L, after.positionMs)
    }

    @Test
    fun upNextLabelAndNoProgressBar() {
        val upNext = LibraryLogic.upNext(entry(9, 1), com.shinibourne.dutchman.data.playback.NextEpisode(1, 6))
        assertEquals("Up next · S1 · E6", LibraryLogic.continueLabel(upNext))
        val anime = LibraryLogic.upNext(entry(4, 1, LibraryKind.ANIME, null, 12), com.shinibourne.dutchman.data.playback.NextEpisode(null, 13))
        assertEquals("Up next · E13", LibraryLogic.continueLabel(anime))
        // A started episode keeps its plain label; a movie has none.
        assertEquals("S1 · E5", LibraryLogic.continueLabel(entry(9, 1, position = 60_000)))
        assertNull(LibraryLogic.continueLabel(entry(1, 1, LibraryKind.MOVIE, null, null)))
        assertFalse(entry(1, 1, LibraryKind.MOVIE, null, null, position = 0).upNext)
    }

    @Test
    fun upNextEntrySurvivesTheCodec() {
        val upNext = LibraryLogic.upNext(entry(9, 1), com.shinibourne.dutchman.data.playback.NextEpisode(1, 6))
        val decoded = LibraryCodec.decodeHistory(LibraryCodec.encodeHistory(listOf(upNext)))
        assertEquals(listOf(upNext), decoded)
        assertTrue(decoded.single().upNext)
    }
}
