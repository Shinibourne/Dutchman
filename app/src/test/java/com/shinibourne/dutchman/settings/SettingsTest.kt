package com.shinibourne.dutchman.settings

import com.shinibourne.dutchman.data.settings.CacheStorage
import com.shinibourne.dutchman.data.torrent.StreamState
import com.shinibourne.dutchman.data.torrent.StreamStatus
import com.shinibourne.dutchman.ui.player.PlayerMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SettingsTest {
    @get:Rule val tmp = TemporaryFolder()

    // --- default player ---

    @Test
    fun playerModeReadsItsStoredName() {
        for (mode in PlayerMode.entries) assertEquals(mode, PlayerMode.fromStored(mode.name))
    }

    @Test
    fun missingOrUnknownPlayerModeIsAuto() {
        assertEquals(PlayerMode.AUTO, PlayerMode.fromStored(null))
        assertEquals(PlayerMode.AUTO, PlayerMode.fromStored(""))
        assertEquals(PlayerMode.AUTO, PlayerMode.fromStored("MPV_ONLY"))
        assertEquals(PlayerMode.AUTO, PlayerMode.fromStored("vlc_only"))
    }

    // --- cache ---

    @Test
    fun torrentRootIsUnderTheCacheDir() {
        val cache = tmp.newFolder("cache")
        assertEquals(File(cache, "torrents"), CacheStorage.torrentRoot(cache))
    }

    @Test
    fun usedBytesSumsEveryFileUnderTheRoot() {
        val root = tmp.newFolder("torrents")
        File(root, "run1/sub").mkdirs()
        File(root, "run1/a.mkv").writeBytes(ByteArray(1000))
        File(root, "run1/sub/b.srt").writeBytes(ByteArray(24))
        File(root, "legacy.part").writeBytes(ByteArray(100))
        assertEquals(1124L, CacheStorage.usedBytes(root))
    }

    @Test
    fun usedBytesIsZeroForAMissingOrEmptyRoot() {
        assertEquals(0L, CacheStorage.usedBytes(File(tmp.root, "nothing")))
        assertEquals(0L, CacheStorage.usedBytes(tmp.newFolder("empty")))
    }

    @Test
    fun clearDeletesEverythingButKeepsTheRoot() {
        val root = tmp.newFolder("torrents")
        File(root, "run1/sub").mkdirs()
        File(root, "run1/a.mkv").writeBytes(ByteArray(10))
        File(root, "legacy.part").writeBytes(ByteArray(10))

        assertTrue(CacheStorage.clear(root))

        assertTrue(root.isDirectory)
        assertEquals(0, root.listFiles()?.size)
        assertEquals(0L, CacheStorage.usedBytes(root))
    }

    @Test
    fun clearOnAMissingRootDoesNothing() {
        assertTrue(CacheStorage.clear(File(tmp.root, "nothing")))
    }

    @Test
    fun cacheCanOnlyBeClearedWhileNoStreamRuns() {
        assertTrue(CacheStorage.canClear(StreamStatus(StreamState.IDLE)))
        assertTrue(CacheStorage.canClear(StreamStatus(StreamState.ERROR)))
        for (state in listOf(StreamState.FETCHING_METADATA, StreamState.BUFFERING, StreamState.READY, StreamState.STALLED)) {
            assertFalse("$state", CacheStorage.canClear(StreamStatus(state)))
        }
    }

    @Test
    fun bytesAreFormattedInBinaryUnits() {
        assertEquals("0 B", CacheStorage.formatBytes(0))
        assertEquals("0 B", CacheStorage.formatBytes(-5))
        assertEquals("1023 B", CacheStorage.formatBytes(1023))
        assertEquals("1.0 KB", CacheStorage.formatBytes(1024))
        assertEquals("340 KB", CacheStorage.formatBytes(340L * 1024))
        assertEquals("1.5 MB", CacheStorage.formatBytes(1536L * 1024))
        assertEquals("340 MB", CacheStorage.formatBytes(340L * 1024 * 1024))
        assertEquals("1.2 GB", CacheStorage.formatBytes((1.2 * 1024 * 1024 * 1024).toLong()))
        assertEquals("10 GB", CacheStorage.formatBytes(10L * 1024 * 1024 * 1024))
    }
}
