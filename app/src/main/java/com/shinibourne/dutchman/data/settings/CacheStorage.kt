package com.shinibourne.dutchman.data.settings

import com.shinibourne.dutchman.data.torrent.RunStorage
import com.shinibourne.dutchman.data.torrent.StreamStatus
import com.shinibourne.dutchman.data.torrent.isStreaming
import java.io.File
import java.util.Locale

/** The temporary torrent cache as the Storage settings see it. Pure JVM: no Android types. */
object CacheStorage {
    /** The directory under the app cache that the torrent engine saves its runs into (see `TorrentEngine.start`). */
    const val DIR_NAME = "torrents"

    fun torrentRoot(cacheDir: File): File = File(cacheDir, DIR_NAME)

    /** Bytes the files under [root] take; 0 when it doesn't exist. Blocking: call from a background thread. */
    fun usedBytes(root: File): Long =
        root.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    /** The cache can only be cleared while no stream runs: the engine is writing into it. */
    fun canClear(status: StreamStatus): Boolean = !status.isStreaming

    /**
     * Deletes everything under [root] and keeps [root] itself. Returns true when nothing is left behind.
     * Blocking: call from a background thread.
     */
    fun clear(root: File): Boolean {
        val entries = root.listFiles()?.toList().orEmpty()
        return RunStorage.deleteAll(entries) == entries.size
    }

    /** "0 B", "340 KB", "1.2 GB": binary units, one decimal below 10. */
    fun formatBytes(bytes: Long): String {
        val value = bytes.coerceAtLeast(0)
        if (value < 1024) return "$value B"
        val units = listOf("KB", "MB", "GB", "TB")
        var scaled = value / 1024.0
        var unit = 0
        while (scaled >= 1024 && unit < units.lastIndex) {
            scaled /= 1024
            unit++
        }
        val pattern = if (scaled < 10) "%.1f %s" else "%.0f %s"
        return String.format(Locale.ROOT, pattern, scaled, units[unit])
    }
}
