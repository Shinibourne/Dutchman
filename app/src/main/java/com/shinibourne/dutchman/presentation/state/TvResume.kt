package com.shinibourne.dutchman.presentation.state

import com.shinibourne.dutchman.data.playback.ResumeEntry
import com.shinibourne.dutchman.data.playback.ResumePolicy

object TvResume {
    /** Resume entries of show [tvId] worth offering, by (season, episode). */
    fun episodes(tvId: Int, entries: Map<String, ResumeEntry>): Map<Pair<Int, Int>, ResumeEntry> =
        entries.mapNotNull { (key, entry) ->
            val parts = key.split(':')
            if (parts.size != 3 || parts[0] != tvId.toString() || !ResumePolicy.shouldOffer(entry)) {
                return@mapNotNull null
            }
            val season = parts[1].toIntOrNull() ?: return@mapNotNull null
            val episode = parts[2].toIntOrNull() ?: return@mapNotNull null
            (season to episode) to entry
        }.toMap()

    /** The furthest unfinished episode: the store has no timestamps to say which was played last. */
    fun latest(episodes: Map<Pair<Int, Int>, ResumeEntry>): Pair<Int, Int>? =
        episodes.keys.maxWithOrNull(compareBy<Pair<Int, Int>> { it.first }.thenBy { it.second })
}
