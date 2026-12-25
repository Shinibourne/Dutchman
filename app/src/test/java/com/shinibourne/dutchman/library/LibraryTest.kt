package com.shinibourne.dutchman.library

import com.shinibourne.dutchman.data.library.HistoryEntry
import com.shinibourne.dutchman.data.library.LibraryCodec
import com.shinibourne.dutchman.data.library.LibraryDocument
import com.shinibourne.dutchman.data.library.LibraryKind
import com.shinibourne.dutchman.data.library.LibraryLogic
import com.shinibourne.dutchman.data.library.StashEntry
import com.shinibourne.dutchman.data.playback.PlaybackItem
import com.shinibourne.dutchman.data.playback.ResumePolicy.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryTest {
    private fun stash(id: Int, at: Long, kind: LibraryKind = LibraryKind.MOVIE, poster: String? = "https://img/$id.jpg") =
        StashEntry(kind, id, "Title $id", poster, at)

    private fun history(
        id: Int,
        at: Long,
        kind: LibraryKind = LibraryKind.MOVIE,
        season: Int? = null,
        episode: Int? = null,
        position: Long = 60_000,
        duration: Long = 600_000
    ) = HistoryEntry(kind, id, "Title $id", "https://img/$id.jpg", season, episode, position, duration, at)

    // --- codec ---

    @Test
    fun stashRoundTrips() {
        val entries = listOf(
            stash(3, 300),
            stash(2, 200, LibraryKind.TV, poster = null),
            stash(1, 100, LibraryKind.ANIME).copy(title = "Quote \" and unicode ☠ \\ title")
        )
        assertEquals(entries, LibraryCodec.decodeStash(LibraryCodec.encodeStash(entries)))
    }

    @Test
    fun historyRoundTrips() {
        val entries = listOf(
            history(1, 500),
            history(2, 400, LibraryKind.TV, season = 2, episode = 5, duration = -1),
            history(3, 300, LibraryKind.ANIME, episode = 12).copy(posterUrl = null)
        )
        assertEquals(entries, LibraryCodec.decodeHistory(LibraryCodec.encodeHistory(entries)))
    }

    @Test
    fun documentRoundTripsBothLists() {
        val document = LibraryDocument(listOf(stash(1, 100)), listOf(history(2, 200, LibraryKind.TV, 1, 3)))
        assertEquals(document, LibraryCodec.decodeDocument(LibraryCodec.encodeDocument(document)))
    }

    @Test
    fun emptyListsRoundTrip() {
        assertEquals(emptyList<StashEntry>(), LibraryCodec.decodeStash(LibraryCodec.encodeStash(emptyList())))
        assertEquals(emptyList<HistoryEntry>(), LibraryCodec.decodeHistory(LibraryCodec.encodeHistory(emptyList())))
    }

    @Test
    fun malformedJsonDecodesToEmptyList() {
        val bad = listOf(
            null, "", "   ", "not json", "{", "[", "[{\"kind\":", "{\"a\":1}", "42", "\"text\"",
            "[1,2,3]", "[] []", "[{\"kind\":\"MOVIE\",\"id\":1,\"title\":\"x\",\"addedAt\":1}] trailing"
        )
        for (raw in bad) {
            assertEquals("stash: $raw", emptyList<StashEntry>(), LibraryCodec.decodeStash(raw))
            assertEquals("history: $raw", emptyList<HistoryEntry>(), LibraryCodec.decodeHistory(raw))
        }
        assertEquals(LibraryDocument(emptyList(), emptyList()), LibraryCodec.decodeDocument("garbage"))
    }

    @Test
    fun invalidEntriesAreDroppedAndTheRestKept() {
        val raw = """[
            {"kind":"MOVIE","id":1,"title":"Good","addedAt":10},
            {"kind":"BOOK","id":2,"title":"Unknown kind","addedAt":10},
            {"kind":"TV","id":3,"addedAt":10},
            {"kind":"TV","id":4,"title":"Future field","addedAt":10,"extra":{"a":[1]}}
        ]"""
        assertEquals(
            listOf(
                StashEntry(LibraryKind.MOVIE, 1, "Good", null, 10),
                StashEntry(LibraryKind.TV, 4, "Future field", null, 10)
            ),
            LibraryCodec.decodeStash(raw)
        )
    }

    // --- stash ---

    @Test
    fun stashIsNewestFirst() {
        var list = emptyList<StashEntry>()
        list = LibraryLogic.toggleStash(list, stash(1, 100))
        list = LibraryLogic.toggleStash(list, stash(2, 300))
        list = LibraryLogic.toggleStash(list, stash(3, 200))
        assertEquals(listOf(2, 3, 1), list.map { it.id })
    }

    @Test
    fun toggleStashAddsThenRemoves() {
        val entry = stash(7, 100)
        val added = LibraryLogic.toggleStash(emptyList(), entry)
        assertTrue(LibraryLogic.isStashed(added, LibraryKind.MOVIE, 7))
        assertFalse(LibraryLogic.isStashed(LibraryLogic.toggleStash(added, entry), LibraryKind.MOVIE, 7))
    }

    @Test
    fun sameIdOfAnotherKindIsAnotherTitle() {
        val list = LibraryLogic.toggleStash(listOf(stash(5, 100, LibraryKind.MOVIE)), stash(5, 200, LibraryKind.TV))
        assertEquals(2, list.size)
        assertEquals(listOf(LibraryKind.TV, LibraryKind.MOVIE), list.map { it.kind })
    }

    // --- history ---

    @Test
    fun historyIsNewestFirstWithOneEntryPerTitle() {
        var list = emptyList<HistoryEntry>()
        list = LibraryLogic.upsertHistory(list, history(1, 100))
        list = LibraryLogic.upsertHistory(list, history(2, 200))
        list = LibraryLogic.upsertHistory(list, history(1, 300, position = 90_000))
        assertEquals(listOf(1, 2), list.map { it.id })
        assertEquals(90_000L, list.first().positionMs)
    }

    @Test
    fun historyIsCappedAtFiftyDroppingTheOldest() {
        var list = emptyList<HistoryEntry>()
        for (i in 1..60) list = LibraryLogic.upsertHistory(list, history(i, i.toLong()))
        assertEquals(50, list.size)
        assertEquals(60, list.first().id)
        assertEquals(11, list.last().id)
        // An existing title updates in place and doesn't count twice.
        list = LibraryLogic.upsertHistory(list, history(11, 1_000))
        assertEquals(50, list.size)
        assertEquals(11, list.first().id)
    }

    // --- episode-finished rule ---

    @Test
    fun saveUpsertsTheCurrentEpisodeAndPosition() {
        val before = listOf(history(9, 100, LibraryKind.TV, 1, 2))
        val after = LibraryLogic.applyPlayback(before, Decision.SAVE, history(9, 200, LibraryKind.TV, 1, 3, position = 120_000))
        assertEquals(1, after.size)
        assertEquals(3, after.single().episode)
        assertEquals(120_000L, after.single().positionMs)
    }

    @Test
    fun clearOnAMovieRemovesIt() {
        val before = listOf(history(1, 100), history(2, 90))
        val after = LibraryLogic.applyPlayback(before, Decision.CLEAR, history(1, 200, position = 590_000))
        assertEquals(listOf(2), after.map { it.id })
    }

    @Test
    fun clearOnAnEpisodeKeepsTheShowWithThatEpisodeFinished() {
        val before = listOf(history(9, 100, LibraryKind.TV, 2, 4))
        val after = LibraryLogic.applyPlayback(
            before, Decision.CLEAR, history(9, 200, LibraryKind.TV, 2, 5, position = 2_900_000, duration = 3_000_000)
        )
        val show = after.single()
        assertEquals(2, show.season)
        assertEquals(5, show.episode)
        assertEquals(3_000_000L, show.positionMs)
        assertEquals(1f, show.progress)
        assertTrue(show.episodeFinished)
    }

    @Test
    fun clearOnAnAnimeEpisodeKeepsTheShowButAnimeMovieIsRemoved() {
        val episode = history(4, 200, LibraryKind.ANIME, episode = 7, position = 1_400_000, duration = 1_440_000)
        assertTrue(LibraryLogic.applyPlayback(emptyList(), Decision.CLEAR, episode).single().episodeFinished)
        val movie = episode.copy(episode = null)
        assertTrue(LibraryLogic.applyPlayback(listOf(movie), Decision.CLEAR, movie).isEmpty())
    }

    @Test
    fun skipChangesNothing() {
        val before = listOf(history(1, 100))
        assertEquals(before, LibraryLogic.applyPlayback(before, Decision.SKIP, history(1, 200)))
    }

    @Test
    fun unfinishedEntryIsNotFinished() {
        assertFalse(history(1, 1, LibraryKind.TV, 1, 1, position = 100, duration = 1000).episodeFinished)
        assertEquals(0f, history(1, 1, duration = -1).progress)
    }

    // --- playback item mapping ---

    @Test
    fun candidateMapsTheItemToAHistoryEntry() {
        val tv = PlaybackItem(1399, 2, 5, "hash", null, libraryTitle = "Show", posterUrl = "p.jpg")
        val entry = LibraryLogic.candidate(tv, 70_000, 3_000_000, 42)!!
        assertEquals(HistoryEntry(LibraryKind.TV, 1399, "Show", "p.jpg", 2, 5, 70_000, 3_000_000, 42), entry)

        val movie = PlaybackItem(603, null, null, "hash", null, libraryTitle = "Film")
        assertEquals(LibraryKind.MOVIE, LibraryLogic.candidate(movie, 1, 2, 3)!!.kind)

        val anime = PlaybackItem(0, null, 12, "hash", null, anilistId = 21, libraryTitle = "Anime")
        val animeEntry = LibraryLogic.candidate(anime, 1, 2, 3)!!
        assertEquals(LibraryKind.ANIME, animeEntry.kind)
        assertEquals(21, animeEntry.id)
        assertNull(animeEntry.season)
        assertEquals(12, animeEntry.episode)
    }

    @Test
    fun candidateNeedsATitle() {
        assertNull(LibraryLogic.candidate(PlaybackItem(1, null, null, "h", null), 1, 2, 3))
        assertNull(LibraryLogic.candidate(PlaybackItem(1, null, null, "h", null, libraryTitle = " "), 1, 2, 3))
    }

    @Test
    fun episodeLabels() {
        assertEquals("S2 · E5", LibraryLogic.episodeLabel(history(1, 1, LibraryKind.TV, 2, 5)))
        assertEquals("E12", LibraryLogic.episodeLabel(history(1, 1, LibraryKind.ANIME, episode = 12)))
        assertNull(LibraryLogic.episodeLabel(history(1, 1)))
    }

    // --- resume keys of a title ---

    @Test
    fun resumeKeysBelongToTheirTitle() {
        assertTrue(LibraryLogic.resumeKeyBelongs("603", LibraryKind.MOVIE, 603))
        assertFalse(LibraryLogic.resumeKeyBelongs("603:1:2", LibraryKind.MOVIE, 603))
        assertFalse(LibraryLogic.resumeKeyBelongs("6030", LibraryKind.MOVIE, 603))

        assertTrue(LibraryLogic.resumeKeyBelongs("1399:2:5", LibraryKind.TV, 1399))
        assertFalse(LibraryLogic.resumeKeyBelongs("13990:2:5", LibraryKind.TV, 1399))
        assertFalse(LibraryLogic.resumeKeyBelongs("1399", LibraryKind.TV, 1399))

        assertTrue(LibraryLogic.resumeKeyBelongs("anilist:21:7", LibraryKind.ANIME, 21))
        assertTrue(LibraryLogic.resumeKeyBelongs("anilist:21", LibraryKind.ANIME, 21))
        assertFalse(LibraryLogic.resumeKeyBelongs("anilist:210:7", LibraryKind.ANIME, 21))
        assertFalse(LibraryLogic.resumeKeyBelongs("anilist:21:7", LibraryKind.TV, 21))
    }
}
