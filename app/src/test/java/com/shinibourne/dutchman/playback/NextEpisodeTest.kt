package com.shinibourne.dutchman.playback

import com.shinibourne.dutchman.data.playback.EpisodeGuide
import com.shinibourne.dutchman.data.playback.NextButtonPolicy
import com.shinibourne.dutchman.data.playback.NextButtonState
import com.shinibourne.dutchman.data.playback.NextEpisode
import com.shinibourne.dutchman.data.playback.NextEpisodes
import com.shinibourne.dutchman.data.playback.PackEpisodes
import com.shinibourne.dutchman.data.playback.PlaybackItem
import com.shinibourne.dutchman.data.playback.SeasonSize
import com.shinibourne.dutchman.data.torrent.EpisodeTarget
import com.shinibourne.dutchman.data.torrent.TorrentFileEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NextEpisodeTest {
    private val seasons = listOf(SeasonSize(0, 4), SeasonSize(1, 10), SeasonSize(2, 8), SeasonSize(3, 6))

    // --- TV ---

    @Test
    fun tvMovesToTheNextEpisodeOfTheSameSeason() {
        assertEquals(NextEpisode(1, 6), NextEpisodes.tv(1, 5, seasons))
        assertEquals(NextEpisode(2, 8), NextEpisodes.tv(2, 7, seasons))
    }

    @Test
    fun tvCrossesTheSeasonBoundaryToEpisodeOne() {
        assertEquals(NextEpisode(2, 1), NextEpisodes.tv(1, 10, seasons))
        assertEquals(NextEpisode(3, 1), NextEpisodes.tv(2, 8, seasons))
    }

    @Test
    fun tvHasNothingAfterTheFinalEpisode() {
        assertNull(NextEpisodes.tv(3, 6, seasons))
    }

    @Test
    fun tvSkipsSpecials() {
        // Season 0 is never a destination, even though it is listed first...
        assertEquals(NextEpisode(2, 1), NextEpisodes.tv(1, 10, listOf(SeasonSize(0, 4), SeasonSize(1, 10), SeasonSize(2, 3))))
        // ...never what makes a show look unfinished, and never a starting point.
        assertNull(NextEpisodes.tv(1, 10, listOf(SeasonSize(0, 4), SeasonSize(1, 10))))
        assertNull(NextEpisodes.tv(0, 1, seasons))
    }

    @Test
    fun tvSkipsSeasonsWithNoEpisodesListed() {
        val gap = listOf(SeasonSize(1, 10), SeasonSize(2, 0), SeasonSize(3, 6))
        assertEquals(NextEpisode(3, 1), NextEpisodes.tv(1, 10, gap))
        assertNull(NextEpisodes.tv(1, 10, listOf(SeasonSize(1, 10), SeasonSize(2, 0))))
    }

    @Test
    fun tvAllowsTheNextEpisodeWhenTheSeasonSizeIsUnknown() {
        assertEquals(NextEpisode(1, 25), NextEpisodes.tv(1, 24, emptyList()))
        assertEquals(NextEpisode(2, 4), NextEpisodes.tv(2, 3, listOf(SeasonSize(2, 0))))
    }

    // --- anime ---

    @Test
    fun animeMovesToTheNextEpisodeUpToTheCount() {
        assertEquals(NextEpisode(null, 13), NextEpisodes.anime(12, 24))
        assertEquals(NextEpisode(null, 24), NextEpisodes.anime(23, 24))
        assertNull(NextEpisodes.anime(24, 24))
        assertNull(NextEpisodes.anime(30, 24))
    }

    @Test
    fun animeWithoutACountAllowsTheNextEpisode() {
        assertEquals(NextEpisode(null, 13), NextEpisodes.anime(12, null))
        assertEquals(NextEpisode(null, 13), NextEpisodes.anime(12, 0))
    }

    // --- labels, targets, guide ---

    @Test
    fun labelsAndTargets() {
        assertEquals("S1 · E6", NextEpisode(1, 6).label)
        assertEquals("E13", NextEpisode(null, 13).label)
        assertEquals(EpisodeTarget(6, 1, isTv = true), NextEpisode(1, 6).target)
        assertEquals(EpisodeTarget(13), NextEpisode(null, 13).target)
    }

    @Test
    fun guideAnswersForTheItemItBelongsTo() {
        val tv = PlaybackItem(1399, 1, 10, "h", null, guide = EpisodeGuide.Tv(seasons))
        assertEquals(NextEpisode(2, 1), tv.nextEpisode)
        val anime = PlaybackItem(0, null, 12, "h", null, anilistId = 21, guide = EpisodeGuide.Anime(12))
        assertNull(anime.nextEpisode)
        assertNull(PlaybackItem(1399, 1, 10, "h", null).nextEpisode)
        assertNull(PlaybackItem(603, null, null, "h", null, guide = EpisodeGuide.Tv(seasons)).nextEpisode)
    }

    // --- "is the next episode in this pack" ---

    private fun f(i: Int, path: String, size: Long = 500_000_000) = TorrentFileEntry(i, path, size)

    private val seasonPack = listOf(
        f(0, "Show.S01.1080p/Show.S01E04.1080p.mkv"),
        f(1, "Show.S01.1080p/Show.S01E05.1080p.mkv"),
        f(2, "Show.S01.1080p/Show.S01E06.1080p.mkv"),
        f(3, "Show.S01.1080p/Show.S01E07.1080p.mkv"),
        f(4, "Show.S01.1080p/readme.txt", 1_000)
    )

    @Test
    fun aSeasonPackHoldsTheNextEpisode() {
        assertTrue(PackEpisodes.contains(seasonPack, NextEpisode(1, 6).target))
    }

    @Test
    fun aSeasonPackLacksTheNextSeasonsFirstEpisode() {
        assertFalse(PackEpisodes.contains(seasonPack, NextEpisode(2, 1).target))
    }

    @Test
    fun aPackEndingAtTheCurrentEpisodeLacksTheNextOne() {
        assertFalse(PackEpisodes.contains(seasonPack, NextEpisode(1, 8).target))
    }

    @Test
    fun aSingleFileTorrentNeverCountsAsHoldingTheNextEpisode() {
        // The selector would fall back to the largest file, which is the episode already playing.
        assertFalse(PackEpisodes.contains(listOf(f(0, "Show.S01E05.1080p.mkv")), NextEpisode(1, 6).target))
    }

    @Test
    fun anAnimeBatchHoldsTheNextEpisode() {
        val batch = listOf(
            f(0, "Show/[G] Show - 11 (1080p).mkv"),
            f(1, "Show/[G] Show - 12 (1080p).mkv"),
            f(2, "Show/[G] Show - 13 (1080p).mkv"),
            f(3, "Show/[G] Show - NCOP1.mkv")
        )
        assertTrue(PackEpisodes.contains(batch, NextEpisode(null, 13).target))
        assertFalse(PackEpisodes.contains(batch, NextEpisode(null, 14).target))
    }

    // --- the "Next" button window ---

    private val duration = 1_440_000L // 24 min

    private fun run(vararg positions: Long): List<Boolean> {
        var state = NextButtonState()
        return positions.map {
            state = NextButtonPolicy.update(state, it, duration)
            state.visible
        }
    }

    @Test
    fun buttonAppearsWithinAMinuteOfTheEnd() {
        assertEquals(listOf(false, false, true, true), run(0, 1_300_000, duration - 60_000, duration - 5_000))
    }

    @Test
    fun buttonAppearsFromNinetyFivePercentOnALongFilm() {
        val long = 7_200_000L // 2 h: 95% is 6 min from the end
        assertFalse(NextButtonPolicy.inWindow(long * 94 / 100, long))
        assertTrue(NextButtonPolicy.inWindow(long * 95 / 100, long))
    }

    @Test
    fun buttonNeedsAKnownDuration() {
        assertFalse(NextButtonPolicy.inWindow(10_000, -1))
        assertFalse(NextButtonPolicy.inWindow(10_000, 0))
    }

    @Test
    fun aSeekBackInsideTheWindowHidesTheButton() {
        val start = duration - 30_000
        assertEquals(listOf(true, true, false, false), run(start, start + 1_000, start - 10_000, start - 9_000))
    }

    @Test
    fun theButtonReturnsAfterLeavingAndReEnteringTheWindow() {
        val start = duration - 30_000
        val outside = duration - 300_000
        assertEquals(listOf(true, false, false, true), run(start, outside, outside + 1_000, duration - 20_000))
    }

    @Test
    fun smallBackwardJitterIsNotASeekBack() {
        val start = duration - 30_000
        assertEquals(listOf(true, true), run(start, start - 500))
    }

    // --- episode names for the player's title line ---

    @Test
    fun guidesKnowTheNamesTheDetailScreenLoaded() {
        val tv = EpisodeGuide.Tv(seasons, mapOf((1 to 5) to "The Door", (2 to 1) to "Return"))
        assertEquals("The Door", tv.episodeTitle(1, 5))
        assertEquals("Return", tv.episodeTitle(2, 1))
        assertNull(tv.episodeTitle(1, 6))
        assertNull(tv.episodeTitle(null, 5))
        val anime = EpisodeGuide.Anime(12, mapOf(5 to "Rebirth"))
        assertEquals("Rebirth", anime.episodeTitle(null, 5))
        assertNull(anime.episodeTitle(null, 6))
        assertNull(anime.episodeTitle(null, null))
    }

    @Test
    fun theNextEpisodesNameComesFromTheSameGuide() {
        val guide = EpisodeGuide.Tv(seasons, mapOf((1 to 10) to "Finale", (2 to 1) to "Return"))
        val next = guide.after(1, 10)!!
        assertEquals("Return", guide.episodeTitle(next.season, next.episode))
        assertNull(EpisodeGuide.Tv(seasons).episodeTitle(next.season, next.episode))
    }
}
