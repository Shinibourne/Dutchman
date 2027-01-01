package com.shinibourne.dutchman.data.library

enum class LibraryKind { MOVIE, TV, ANIME }

/** A bookmarked title ("Your stash"). [id] is the tmdbId, or the AniList id for [LibraryKind.ANIME]. */
data class StashEntry(
    val kind: LibraryKind,
    val id: Int,
    val title: String,
    val posterUrl: String?,
    val addedAt: Long
)

/**
 * The last thing watched of one title ("Continue the voyage"). [season] is set for TV only; [episode] for TV and
 * anime episodes, null for a movie. A finished episode is stored with [positionMs] == [durationMs].
 */
data class HistoryEntry(
    val kind: LibraryKind,
    val id: Int,
    val title: String,
    val posterUrl: String?,
    val season: Int?,
    val episode: Int?,
    val positionMs: Long,
    /** -1 when the player didn't know it. */
    val durationMs: Long,
    val updatedAt: Long
) {
    /** The key its resume position is kept under; see `PlaybackItem.key`. */
    val resumeKey: String
        get() = when (kind) {
            LibraryKind.ANIME -> listOfNotNull("anilist", id, episode).joinToString(":")
            LibraryKind.TV -> "$id:$season:$episode"
            LibraryKind.MOVIE -> id.toString()
        }

    /** 0..1; 0 when the duration is unknown. */
    val progress: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    val episodeFinished: Boolean
        get() = episode != null && durationMs > 0 && positionMs >= durationMs

    /**
     * An episode the viewer has not started: what the history holds after the episode before it finished.
     * Playback is only saved from 10 s in, so an episode entry at position 0 is never partway through.
     */
    val upNext: Boolean
        get() = episode != null && positionMs == 0L
}

/** Everything the library holds, as one unit for a later backup export/import. */
data class LibraryDocument(
    val stash: List<StashEntry>,
    val history: List<HistoryEntry>
)
