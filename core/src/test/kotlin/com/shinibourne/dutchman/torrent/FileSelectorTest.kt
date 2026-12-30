package com.shinibourne.dutchman.torrent

import com.shinibourne.dutchman.data.torrent.EpisodeTarget
import com.shinibourne.dutchman.data.torrent.FileSelector
import com.shinibourne.dutchman.data.torrent.MagnetUri
import com.shinibourne.dutchman.data.torrent.TorrentFileEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FileSelectorTest {
    private fun f(i: Int, path: String, size: Long) = TorrentFileEntry(i, path, size)

    private val files = listOf(
        f(0, "Show/readme.txt", 1_000),
        f(1, "Show/sample.mkv", 50_000_000),
        f(2, "Show/Show.S01E01.mkv", 900_000_000),
        f(3, "Show/Show.S01E02.mkv", 950_000_000),
        f(4, "Show/cover.jpg", 200_000_000)
    )

    @Test fun findsAnEpisodeInAFolderNamedByWindows() {
        val list = (1..5).map {
            val path = "[Group] Show (S01-S04) [1080p]\\Season 1\\[Group] Show - 0$it [1080p].mkv"
            f(it, FileSelector.torrentPath(path, '\\'), 500_000_000)
        }
        assertEquals(4, FileSelector.select(list, null, EpisodeTarget(4, 1)))
        // Elsewhere a backslash is just a character in a name.
        assertEquals("a\\b/c.mkv", FileSelector.torrentPath("a\\b/c.mkv", '/'))
    }

    @Test fun usesFileIdxWhenValid() = assertEquals(2, FileSelector.select(files, 2))

    @Test fun fileIdxIsNotRequiredToBeVideo() = assertEquals(4, FileSelector.select(files, 4))

    @Test fun fallsBackToLargestVideoWhenNoIdx() = assertEquals(3, FileSelector.select(files, null))

    @Test fun fallsBackWhenIdxOutOfRange() {
        assertEquals(3, FileSelector.select(files, 99))
        assertEquals(3, FileSelector.select(files, -1))
    }

    @Test fun ignoresLargerNonVideo() {
        val list = listOf(f(0, "a.iso", 9_000_000_000), f(1, "b.mp4", 10))
        assertEquals(1, FileSelector.select(list, null))
    }

    @Test fun noVideoReturnsNull() {
        assertNull(FileSelector.select(listOf(f(0, "a.txt", 1), f(1, "b.nfo", 2)), null))
        assertNull(FileSelector.select(emptyList(), null))
    }

    @Test fun extensionMatchingIsCaseInsensitive() =
        assertEquals(0, FileSelector.select(listOf(f(0, "MOVIE.MKV", 5)), null))

    @Test fun padFilesAreSkipped() {
        val list = listOf(f(0, "x/.pad/12345.mkv", 9_999), f(1, "x/movie.mp4", 10))
        assertEquals(1, FileSelector.select(list, null))
        assertEquals(1, FileSelector.select(list, 0))
    }

    @Test fun videoDetection() {
        assertTrue(FileSelector.isVideo("dir.with.dots/movie.webm"))
        assertFalse(FileSelector.isVideo("movie"))
        assertFalse(FileSelector.isVideo("dir.mkv/readme"))
    }

    @Test fun magnetBuild() {
        val hash = "ABCDEF0123456789ABCDEF0123456789ABCDEF01"
        val uri = MagnetUri.build(hash, listOf("udp://t.example:80/announce", " ", "udp://t.example:80/announce"))
        val source = "&tr=udp%3A%2F%2Ft.example%3A80%2Fannounce"
        assertTrue(uri.startsWith("magnet:?xt=urn:btih:abcdef0123456789abcdef0123456789abcdef01$source"))
        assertEquals(1, Regex(Regex.escape(source)).findAll(uri).count())
        assertEquals(1 + MagnetUri.DEFAULT_TRACKERS.size, Regex("&tr=").findAll(uri).count())
        assertFalse(MagnetUri.isValidInfoHash("xyz"))
    }
}

class MagnetHexTest {
    @Test fun hexToBytes() {
        val b = MagnetUri.hexToBytes("00ff10" + "0".repeat(34))
        assertEquals(20, b.size)
        assertEquals(0.toByte(), b[0])
        assertEquals(0xff.toByte(), b[1])
        assertEquals(0x10.toByte(), b[2])
    }
}
