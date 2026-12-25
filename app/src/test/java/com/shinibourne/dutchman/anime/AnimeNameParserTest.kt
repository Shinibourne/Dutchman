package com.shinibourne.dutchman.anime

import com.shinibourne.dutchman.data.anime.AnimeNameParser
import com.shinibourne.dutchman.data.anime.AnimeTitles
import com.shinibourne.dutchman.data.torrent.EpisodeTarget
import com.shinibourne.dutchman.data.torrent.FileSelector
import com.shinibourne.dutchman.data.torrent.TorrentFileEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AnimeNameParserTest {
    private fun parse(name: String) = AnimeNameParser.parse(name)

    @Test fun fansubSingle() {
        val r = parse("[SubsPlease] Sousou no Frieren - 05 (1080p) [F02B9643].mkv")
        assertEquals("SubsPlease", r.group)
        assertEquals("Sousou no Frieren", r.title)
        assertEquals(5..5, r.episodes)
        assertFalse(r.isBatch)
    }

    @Test fun seasonEpisode() {
        val r = parse("Frieren.Beyond.Journeys.End.S01E05.1080p.WEB-DL.H.264.mkv")
        assertEquals("Frieren Beyond Journeys End", r.title)
        assertEquals(1, r.season)
        assertEquals(5..5, r.episodes)
    }

    @Test fun batches() {
        assertEquals(1..12, parse("[Judas] Mob Psycho 100 - 01-12 [1080p][Batch]").episodes)
        assertEquals(1..28, parse("[Group] Sousou no Frieren (01-28) (BD 1080p)").episodes)
        assertEquals(1..12, parse("[Group] Some Show 01 ~ 12 [720p]").episodes)
        val whole = parse("[Group] Some Show (Season 2) [Batch]")
        assertTrue(whole.isBatch)
        assertNull(whole.episodes)
        assertEquals(2, whole.season)
    }

    @Test fun absoluteNumberingAndNumbersInTitles() {
        assertEquals(1089..1089, parse("[Erai-raws] One Piece - 1089 [1080p].mkv").episodes)
        val mob = parse("[Group] Mob Psycho 100 - 05v2 [1080p].mkv")
        assertEquals("Mob Psycho 100", mob.title)
        assertEquals(5..5, mob.episodes)
        val sequel = parse("[Group] Kaiju No. 8 S2 - 03 (1080p).mkv")
        assertEquals(2, sequel.season)
        assertEquals(3..3, sequel.episodes)
    }

    @Test fun titleAndSeasonMatching() {
        val titles = listOf("Frieren: Beyond Journey's End", "Sousou no Frieren")
        fun ok(name: String, list: List<String> = titles, ep: Int = 5) =
            AnimeTitles.accepts(parse(name), list, ep, null)
        assertTrue(ok("[A] Sousou no Frieren - 05 [1080p].mkv"))
        assertTrue(ok("[A] Sousou no Frieren / Frieren - Beyond Journey's End - 05 [1080p]"))
        assertFalse(ok("[A] Sousou no Frieren - 06 [1080p].mkv"))
        assertFalse(ok("[A] Sousou no Frieren Mini Anime - 05 [1080p].mkv"))
        assertFalse(ok("[A] Sousou no Frieren S2 - 05 [1080p].mkv"))
        val second = listOf("Sousou no Frieren 2nd Season")
        assertTrue(ok("[A] Sousou no Frieren S2 - 05 [1080p].mkv", second))
        assertFalse(ok("[A] Sousou no Frieren - 05 [1080p].mkv", second))
    }

    private fun files(vararg paths: String) = paths.mapIndexed { i, p -> TorrentFileEntry(i, p, 1_000L - i) }

    @Test fun picksEpisodeFromBatch() {
        val batch = files(
            "Show/Extras/[G] Show - 02 [Menu].mkv",
            "Show/[G] Show - NCOP2.mkv",
            "Show/[G] Show - 01 (1080p).mkv",
            "Show/[G] Show - 02 (1080p).mkv",
            "Show/[G] Show - SP02.mkv",
            "Show/[G] Show - NCED.mkv"
        )
        assertEquals(3, FileSelector.select(batch, null, EpisodeTarget(2)))
        assertNull(FileSelector.select(batch, null, EpisodeTarget(9)))
        assertEquals(2, FileSelector.select(batch, 2, EpisodeTarget(2)))
    }

    @Test fun picksSeasonFromMultiSeasonBatch() {
        val batch = files("S1/Show S01E05.mkv", "S2/Show S02E05.mkv")
        assertEquals(1, FileSelector.select(batch, null, EpisodeTarget(5, 2)))
        assertEquals(0, FileSelector.select(batch, null, EpisodeTarget(5)))
    }

    @Test fun bareNumberFilesAndSingleFile() {
        assertEquals(1, FileSelector.select(files("a/01.mkv", "a/02.mkv"), null, EpisodeTarget(2)))
        assertEquals(0, FileSelector.select(files("movie.mkv"), null, EpisodeTarget(7)))
    }
}
