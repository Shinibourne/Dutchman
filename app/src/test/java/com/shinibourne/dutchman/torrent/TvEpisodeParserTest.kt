package com.shinibourne.dutchman.torrent

import com.shinibourne.dutchman.data.torrent.TvEpisode
import com.shinibourne.dutchman.data.torrent.TvEpisodeParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TvEpisodeParserTest {
    private fun check(path: String, season: Int, episodes: IntRange) =
        assertEquals(path, TvEpisode(season, episodes), TvEpisodeParser.parse(path))

    @Test fun seasonEpisode() {
        check("Show.S02E05.1080p.WEB.mkv", 2, 5..5)
        check("Show - S02E05 - Title.mkv", 2, 5..5)
        check("show.s02e05.mkv", 2, 5..5)
    }

    @Test fun crossed() = check("show.2x05.720p.mkv", 2, 5..5)

    @Test fun folderStyle() {
        check("Season 02/Show E05.mkv", 2, 5..5)
        check("Show/Season 2/Episode 5.mkv", 2, 5..5)
        check("Show/S02/show e05.mkv", 2, 5..5)
    }

    @Test fun multiEpisode() {
        check("Show.S02E05E06.mkv", 2, 5..6)
        check("Show.S02E05-E06.mkv", 2, 5..6)
    }

    @Test fun yearsAndResolutionsAreNotEpisodes() {
        listOf(
            "Show.2024.1080p.mkv", "Show.1999.720p.mkv", "Show 480.mkv", "Show.2160p.mkv",
            "Show.1920x1080.mkv", "Season 02/Show.2024.1080p.mkv"
        ).forEach { assertNull(it, TvEpisodeParser.parse(it)) }
    }
}
