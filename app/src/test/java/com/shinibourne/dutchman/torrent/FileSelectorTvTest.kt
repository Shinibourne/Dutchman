package com.shinibourne.dutchman.torrent

import com.shinibourne.dutchman.data.torrent.EpisodeTarget
import com.shinibourne.dutchman.data.torrent.FileSelector
import com.shinibourne.dutchman.data.torrent.TorrentFileEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FileSelectorTvTest {
    private val mb = 1024L * 1024
    private val target = EpisodeTarget(episode = 5, season = 2, isTv = true)

    private fun f(i: Int, path: String, size: Long = 500 * mb) = TorrentFileEntry(i, path, size)

    /** Index n-1 is episode n. */
    private val pack = (1..10).map { f(it - 1, "Show/Show.S02E%02d.mkv".format(it)) } +
        f(10, "Show/Show.S02E05.sample.mkv", 30 * mb) +
        f(11, "Show/Extras/Show.S02E05.Behind.mkv", 900 * mb)

    @Test fun picksEpisodeFromPack() = assertEquals(4, FileSelector.select(pack, null, target))

    @Test fun wrongFileIdxIsIgnored() = assertEquals(4, FileSelector.select(pack, 2, target))

    @Test fun unmarkedFileIdxIsKept() {
        val files = listOf(f(0, "Show/a.mkv"), f(1, "Show/b.mkv"))
        assertEquals(1, FileSelector.select(files, 1, target))
    }

    @Test fun missingEpisodeIsNull() =
        assertNull(FileSelector.select(pack.filter { "E05" !in it.path }, null, target))

    @Test fun singleFileIsKept() =
        assertEquals(0, FileSelector.select(listOf(f(0, "Show.S02E09.mkv")), null, target))

    @Test fun folderStyle() {
        val files = listOf(
            f(0, "Show/Season 01/Show E05.mkv"),
            f(1, "Show/Season 02/Show E04.mkv"),
            f(2, "Show/Season 02/Show E05.mkv")
        )
        assertEquals(2, FileSelector.select(files, null, target))
    }

    @Test fun movieStillPicksLargest() {
        val files = listOf(f(0, "a.mkv"), f(1, "b.mkv", 900 * mb), f(2, "c.mkv"))
        assertEquals(1, FileSelector.select(files, null, null))
    }

    @Test fun animeTargetStillTrustsFileIdx() =
        assertEquals(2, FileSelector.select(pack, 2, EpisodeTarget(episode = 5, season = 2)))
}
