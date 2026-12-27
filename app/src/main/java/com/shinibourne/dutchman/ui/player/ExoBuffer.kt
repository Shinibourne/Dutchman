package com.shinibourne.dutchman.ui.player

/** How much video ExoPlayer may hold in memory. */
object ExoBuffer {
    private const val MB = 1024 * 1024
    private const val MAX = 64 * MB
    private const val MIN = 24 * MB

    /**
     * A quarter of the app's heap limit [maxHeap], at most 64 MB: about 50 s of an ordinary 1080p file. ExoPlayer's own
     * limit is over 130 MB whatever the phone, more than half of what a cheap one gives an app.
     */
    fun bytes(maxHeap: Long): Int = (maxHeap / 4).coerceIn(MIN.toLong(), MAX.toLong()).toInt()
}
