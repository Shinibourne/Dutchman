package com.shinibourne.dutchman.torrent

import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.addon.TorrentParser
import com.shinibourne.dutchman.data.torrent.FileSelector
import com.shinibourne.dutchman.data.torrent.TorrentFileEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NeverVideoTest {
    private fun option(label: String, seeders: Int) =
        TorrentOption(label, null, "1080p", null, seeders, label, null, emptyList(), "x")

    @Test fun archivesAndProgramsAreNeverVideo() {
        listOf(
            "show.s01e01.1080p.web.h264-cakes[EZTVx.to].zip", "Show.S01E01.RAR", "Movie.2026.1080p.exe",
            "Show.S01E01.1080p.zip [EZTV]", "Show.S01E01.zip[EZTVx.to]"
        ).forEach { assertTrue(it, FileSelector.isNeverVideo(it)) }
    }

    @Test fun realReleasesAreKept() {
        listOf(
            "Show.S01E01.1080p.HEVC.x265-MeGusta[EZTVx.to].mkv", "Show.S01E01.1080p.WEB.h264-GRP", "Movie (2026) [1080p] [5.1]",
            "[Erai-raws] One Piece - 1127 [1080p][A3EB9FE7]", "www.site.com - Movie 2026", ""
        ).forEach { assertFalse(it, FileSelector.isNeverVideo(it)) }
    }

    @Test fun rankDropsThemHoweverManySeeders() {
        val ranked = TorrentParser.rank(listOf(option("Show.S01E01.1080p.zip", 6986), option("Show.S01E01.1080p.mkv", 20)))
        assertEquals(listOf("Show.S01E01.1080p.mkv"), ranked.map { it.label })
    }

    @Test fun theVideoIsPickedOverAListedArchive() {
        val files = listOf(TorrentFileEntry(0, "Show/setup.zip", 900), TorrentFileEntry(1, "Show/Show.S01E01.mkv", 500))
        assertEquals(1, FileSelector.select(files, 0))
    }
}
