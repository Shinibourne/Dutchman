package com.shinibourne.dutchman.playback

import com.shinibourne.dutchman.data.playback.AnimeResume
import com.shinibourne.dutchman.data.playback.ResumeEntry
import com.shinibourne.dutchman.data.playback.ResumeOption
import com.shinibourne.dutchman.data.torrent.EpisodeTarget
import com.shinibourne.dutchman.data.torrent.StreamPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResumeOptionTest {
    private fun entry(fileIdx: Int? = 2, hash: String = "abc123") = ResumeEntry(600_000, 7_200_000, hash, fileIdx)

    @Test
    fun movieKeepsHashFileIdxAndLabel() {
        val option = ResumeOption.from(entry(), "Heat")!!
        assertEquals("abc123", option.infoHash)
        assertEquals(2, option.fileIdx)
        assertEquals("Heat", option.label)
        assertNull(option.target)
    }

    @Test
    fun tvEpisodeTargetsSeasonAndEpisode() {
        val option = ResumeOption.from(entry(fileIdx = 4), "Severance", season = 1, episode = 5)!!
        assertEquals(4, option.fileIdx)
        assertEquals(EpisodeTarget(5, 1, isTv = true), option.target)
    }

    @Test
    fun animeEpisodeTargetsEpisodeOnly() {
        val option = ResumeOption.from(entry(), "Frieren", episode = 12, anilistId = 154587)!!
        assertEquals(EpisodeTarget(12), option.target)
    }

    @Test
    fun nullFileIdxStaysNullAndKeepsTarget() {
        val option = ResumeOption.from(entry(fileIdx = null), "Show", season = 2, episode = 3)!!
        assertNull(option.fileIdx)
        assertEquals(EpisodeTarget(3, 2, isTv = true), option.target)
    }

    @Test
    fun unknownSizeAndRuntimeUseDefaultBitrate() {
        val option = ResumeOption.from(entry(), "Heat")!!
        assertNull(option.sizeBytes)
        assertNull(option.runtimeSeconds)
        assertEquals(
            StreamPlan.DEFAULT_BYTES_PER_SEC,
            StreamPlan.bytesPerSec(option.sizeBytes ?: 0L, option.runtimeSeconds)
        )
    }

    @Test
    fun blankHashGivesNoOption() {
        assertNull(ResumeOption.from(entry(hash = ""), "Heat"))
    }

    @Test
    fun animeResumePicksFurthestOfferedEpisode() {
        val entries = mapOf(
            "anilist:7:3" to entry(),
            "anilist:7:9" to entry(),
            "anilist:8:20" to entry(),
            "anilist:7:11" to ResumeEntry(1_000, 7_200_000, "abc", null), // under the minimum position
            "603" to entry()
        )
        val (episode, _) = AnimeResume.latest(7, entries)!!
        assertEquals(9, episode)
        assertTrue(AnimeResume.latest(99, entries) == null)
    }

    @Test
    fun animeMovieEntryHasNoEpisode() {
        val (episode, _) = AnimeResume.latest(5, mapOf("anilist:5" to entry()))!!
        assertNull(episode)
    }
}
