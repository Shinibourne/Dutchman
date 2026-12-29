package com.shinibourne.dutchman.ui.image

import java.io.File

/** Settings of the app-wide Coil loader. Pure JVM so the numbers and the folder are testable. */
object ImageCacheConfig {
    /** Under cacheDir, but not under the torrent cache: Settings "Clear cache" only empties `torrents`. */
    const val DIR_NAME = "posters"
    const val DISK_BYTES = 250L * 1024 * 1024
    const val MEMORY_PERCENT = 0.25
    const val CROSSFADE_MS = 150

    fun directory(cacheDir: File): File = File(cacheDir, DIR_NAME)

    /** Where Coil 2 kept them, until 1.2.0. */
    fun oldDirectory(cacheDir: File): File = File(cacheDir, "image_cache")
}

/**
 * A poster's size in rows, and the size every poster request uses, so rows, grids and prefetch share cache entries.
 * [gridMinDp] is the least a column of a poster grid gets: three columns on phones.
 */
enum class TileSize(val widthDp: Int, val heightDp: Int, val gridMinDp: Int) {
    PHONE(108, 160, 100), BIG(144, 214, 136);

    fun widthPx(density: Float): Int = px(widthDp, density)
    fun heightPx(density: Float): Int = px(heightDp, density)

    private fun px(dp: Int, density: Float): Int = Math.round(dp * density).coerceAtLeast(1)
}

/** Which off-screen posters to warm into the caches. */
object PosterPrefetch {
    const val AHEAD = 10

    /**
     * Up to [ahead] URLs of the items after [lastVisible], skipping nulls (non-poster grid items keep indices aligned)
     * and anything in [queued]. Nothing before a first layout ([lastVisible] < 0).
     */
    fun next(urls: List<String?>, lastVisible: Int, queued: Set<String>, ahead: Int = AHEAD): List<String> {
        if (lastVisible < 0) return emptyList()
        val from = lastVisible + 1
        val to = minOf(urls.size, from + ahead)
        if (from >= to) return emptyList()
        return urls.subList(from, to).filterNotNull().filter { it !in queued }.distinct()
    }
}

/** Grid scroll is reset only when the thing shown changes, not when the screen is re-entered. */
object ScrollReset {
    fun shouldReset(seenKey: String, key: String): Boolean = seenKey != key
}
