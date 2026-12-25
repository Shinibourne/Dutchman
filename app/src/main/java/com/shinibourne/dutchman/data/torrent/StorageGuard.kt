package com.shinibourne.dutchman.data.torrent

/**
 * Pure rules for the temporary streaming cache. The cache is deleted when playback ends;
 * these rules only decide when it is too big (or the device too full) to keep fetching.
 */
object StorageGuard {
    /** Default cap on bytes downloaded into the temporary cache. A user setting may replace it later. */
    const val DEFAULT_CACHE_CAP_BYTES = 10L * 1024 * 1024 * 1024

    /** Free space always left untouched on the device. */
    const val RESERVE_BYTES = 500L * 1024 * 1024

    /** Minimum usable space (free minus reserve) required to start streaming. */
    const val MIN_START_BYTES = 2L * 1024 * 1024 * 1024

    const val ERROR_NOT_ENOUGH_STORAGE = "Not enough free storage to stream"
    const val ERROR_CACHE_FULL = "Temporary cache full"

    /** Share of [limit] at which background prefetch is turned off. */
    const val PREFETCH_OFF_PERCENT = 90

    /** NORMAL: window + prefetch. WINDOW_ONLY: window only. FULL: no new window pieces either. */
    enum class Mode { NORMAL, WINDOW_ONLY, FULL }

    fun hasEnoughToStart(freeBytes: Long): Boolean = freeBytes - RESERVE_BYTES >= MIN_START_BYTES

    /** Most bytes the cache may hold: min(cap, free − reserve). */
    fun limit(freeBytes: Long, capBytes: Long): Long = minOf(capBytes, freeBytes - RESERVE_BYTES)

    fun mode(downloadedBytes: Long, freeBytes: Long, capBytes: Long): Mode {
        val limit = limit(freeBytes, capBytes)
        return when {
            downloadedBytes >= limit -> Mode.FULL
            downloadedBytes * 100 >= limit * PREFETCH_OFF_PERCENT -> Mode.WINDOW_ONLY
            else -> Mode.NORMAL
        }
    }

    /**
     * @param downloadedBytes bytes the torrent has actually downloaded (not file lengths, which count sparse files in full)
     * @param freeBytes free space measured before the download started
     */
    fun shouldStop(downloadedBytes: Long, freeBytes: Long, capBytes: Long): Boolean =
        downloadedBytes >= limit(freeBytes, capBytes)
}
