package com.shinibourne.dutchman.debrid

import com.shinibourne.dutchman.data.debrid.CachedFilesCache
import com.shinibourne.dutchman.data.debrid.DebridFile
import com.shinibourne.dutchman.data.debrid.DebridFiles
import com.shinibourne.dutchman.data.debrid.HashBatches
import com.shinibourne.dutchman.data.debrid.HttpRanges
import com.shinibourne.dutchman.data.debrid.ContentRange
import com.shinibourne.dutchman.data.debrid.RetryPolicy
import com.shinibourne.dutchman.data.torrent.EpisodeTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DebridLogicTest {
    private fun file(id: Int?, name: String, size: Long = 1_000_000_000) =
        DebridFile(id, name, name.substringAfterLast('/'), size)

    @Test fun hashesAreBatchedByHundred() {
        val hashes = (1..250).map { "%040x".format(it) }
        assertEquals(listOf(100, 100, 50), HashBatches.of(hashes + hashes.first().uppercase() + "bad").map { it.size })
    }

    @Test fun picksEpisodeAndFileIdx() {
        val files = listOf(file(0, "S/Show.S01E01.mkv"), file(1, "S/Show.S01E02.mkv"))
        val second = EpisodeTarget(2, 1, isTv = true)
        assertEquals(1, DebridFiles.pick(files, null, second)?.id)
        assertEquals(1, DebridFiles.pick(files, 1, second)?.id)
        // The same without ids, as checkcached may list them.
        assertEquals("Show.S01E02.mkv", DebridFiles.pick(files.map { it.copy(id = null) }, 1, second)?.shortName)
        assertNull(DebridFiles.pick(files, null, EpisodeTarget(9, 1, isTv = true)))
        assertNull(DebridFiles.pick(listOf(file(0, "a.txt")), null, null))
    }

    /** TorBox numbered a big pack its own way: the index of the episode was an extra there. */
    @Test fun anExtraIsNotTakenForTheEpisode() {
        val pack = listOf(
            file(7, "Show/Extras/Making of the Song.mkv"), file(8, "Show/Season 5/Show S05E38.mkv"), file(9, "Show/Season 5/Show S05E39.mkv")
        )
        val wanted = EpisodeTarget(38, 5, isTv = true)
        assertEquals(8, DebridFiles.pick(pack, 7, wanted)?.id)
        assertEquals(8, DebridFiles.pick(pack, 9, wanted)?.id)
        assertEquals(8, DebridFiles.pick(pack, 8, wanted)?.id)
        // Nothing else names it: the index is all there is.
        assertEquals(7, DebridFiles.pick(pack, 7, EpisodeTarget(50, 5, isTv = true))?.id)
        val anime = listOf(file(0, "A/Menu.mkv"), file(1, "A/[G] Show - 04.mkv"), file(2, "A/[G] Show - 29.mkv"))
        assertEquals(1, DebridFiles.pick(anime, 0, EpisodeTarget(4))?.id)
        // Numbered on from the season before: the index knows better than the number.
        assertEquals(2, DebridFiles.pick(anime, 2, EpisodeTarget(4))?.id)
    }

    @Test fun movieTakesTheLargestVideoWhateverTheIndex() {
        val files = listOf(
            DebridFile(0, "M/Sample.mkv", "Sample.mkv", 40L * 1024 * 1024),
            DebridFile(1, "M/Movie.2020.1080p.mkv", "Movie.2020.1080p.mkv", 2L * 1024 * 1024 * 1024)
        )
        assertEquals(1, DebridFiles.pick(files, 0, null)?.id)
    }

    @Test fun retryPolicy() {
        assertEquals(listOf(2_000L, 5_000L, 15_000L, null), (0..3).map { RetryPolicy.delayMs(500, null, it) })
        assertEquals(2_000L, RetryPolicy.delayMs(200, "DATABASE_ERROR", 0))
        assertEquals(10_000L, RetryPolicy.delayMs(429, null, 0))
        assertNull(RetryPolicy.delayMs(429, null, 1))
        assertNull(RetryPolicy.delayMs(403, "AUTH_ERROR", 0))
        assertNull(RetryPolicy.delayMs(200, "ACTIVE_LIMIT", 0))
    }

    @Test fun ranges() {
        assertEquals("bytes=5-9", HttpRanges.header(5, 9))
        assertEquals("bytes=5-", HttpRanges.header(5))
        assertEquals(ContentRange(0, 0, 1234), HttpRanges.parseContentRange("bytes 0-0/1234"))
        assertEquals(ContentRange(1, 2, null), HttpRanges.parseContentRange("bytes 1-2/*"))
        assertNull(HttpRanges.parseContentRange("bytes */1234"))
        assertNull(HttpRanges.parseContentRange(null))
    }

    @Test fun cacheExpiresAfterThirtyMinutes() {
        var now = 0L
        val cache = CachedFilesCache(nowMs = { now })
        cache.put("AB", emptyList())
        assertEquals(emptyList<DebridFile>(), cache.get("ab"))
        now = CachedFilesCache.TTL_MS
        assertNull(cache.get("ab"))
    }
}
