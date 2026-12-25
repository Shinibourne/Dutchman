package com.shinibourne.dutchman.data.library

import com.shinibourne.dutchman.data.playback.EpisodeGuide
import com.shinibourne.dutchman.data.playback.NextEpisode
import com.shinibourne.dutchman.data.playback.PlaybackItem
import com.shinibourne.dutchman.data.playback.ResumePolicy

/** The rules of the two lists, as pure functions over immutable lists. Both lists are kept newest first. */
object LibraryLogic {
    const val HISTORY_CAP = 50

    // --- stash ---

    fun isStashed(stash: List<StashEntry>, kind: LibraryKind, id: Int): Boolean =
        stash.any { it.kind == kind && it.id == id }

    /** Removes the entry if present, else adds it. */
    fun toggleStash(stash: List<StashEntry>, entry: StashEntry): List<StashEntry> =
        if (isStashed(stash, entry.kind, entry.id)) {
            stash.filterNot { it.kind == entry.kind && it.id == entry.id }
        } else {
            (listOf(entry) + stash).sortedByDescending { it.addedAt }
        }

    // --- history ---

    /** One entry per title: replaces the title's entry, then keeps the [cap] newest. */
    fun upsertHistory(history: List<HistoryEntry>, entry: HistoryEntry, cap: Int = HISTORY_CAP): List<HistoryEntry> =
        (listOf(entry) + history.filterNot { it.kind == entry.kind && it.id == entry.id })
            .sortedByDescending { it.updatedAt }
            .take(cap)

    fun removeHistory(history: List<HistoryEntry>, kind: LibraryKind, id: Int): List<HistoryEntry> =
        history.filterNot { it.kind == kind && it.id == id }

    /**
     * Applies the player's resume decision to the history, mirroring the resume store:
     * SAVE upserts the title at [candidate]'s episode and position; CLEAR removes a movie; SKIP changes nothing.
     * CLEAR on an episode depends on [guide]: with one, the title moves to the next episode at position 0 ("up next"),
     * or leaves the history after its final episode; without one (episodes unknown) the title stays with that episode
     * stored as finished.
     */
    fun applyPlayback(
        history: List<HistoryEntry>,
        decision: ResumePolicy.Decision,
        candidate: HistoryEntry,
        guide: EpisodeGuide? = null
    ): List<HistoryEntry> = when (decision) {
        ResumePolicy.Decision.SAVE -> upsertHistory(history, candidate)
        ResumePolicy.Decision.CLEAR ->
            if (candidate.episode == null) {
                removeHistory(history, candidate.kind, candidate.id)
            } else if (guide != null) {
                val next = guide.after(candidate.season, candidate.episode)
                if (next == null) removeHistory(history, candidate.kind, candidate.id)
                else upsertHistory(history, upNext(candidate, next))
            } else {
                // CLEAR only happens past 95% of a known duration, so the duration is positive here.
                val finished = candidate.copy(positionMs = candidate.durationMs.takeIf { it > 0 } ?: candidate.positionMs)
                upsertHistory(history, finished)
            }
        ResumePolicy.Decision.SKIP -> history
    }

    /** [finished]'s title, moved on to [next] at position 0. */
    fun upNext(finished: HistoryEntry, next: NextEpisode): HistoryEntry =
        finished.copy(season = next.season, episode = next.episode, positionMs = 0L, durationMs = -1L)

    /** The history entry for what [item] is playing at [positionMs]; null when the item carries no title. */
    fun candidate(item: PlaybackItem, positionMs: Long, durationMs: Long, now: Long): HistoryEntry? {
        val title = item.libraryTitle?.takeIf { it.isNotBlank() } ?: return null
        return HistoryEntry(
            kind = item.libraryKind,
            id = item.libraryId,
            title = title,
            posterUrl = item.posterUrl,
            season = item.season.takeIf { item.libraryKind == LibraryKind.TV },
            episode = item.episode,
            positionMs = positionMs,
            durationMs = durationMs,
            updatedAt = now
        )
    }

    /** "S2 · E5" for a TV episode, "E5" for an anime episode, null for a movie. */
    fun episodeLabel(entry: HistoryEntry): String? {
        val episode = entry.episode ?: return null
        return if (entry.season != null) "S${entry.season} · E$episode" else "E$episode"
    }

    /** [episodeLabel], led by "Up next · " for an episode not yet started. */
    fun continueLabel(entry: HistoryEntry): String? =
        episodeLabel(entry)?.let { if (entry.upNext) "Up next · $it" else it }

    /** Whether the resume-store [key] belongs to the title ([kind], [id]); see [PlaybackItem.key]. */
    fun resumeKeyBelongs(key: String, kind: LibraryKind, id: Int): Boolean = when (kind) {
        LibraryKind.MOVIE -> key == id.toString()
        LibraryKind.TV -> key.startsWith("$id:") && !key.startsWith("anilist:")
        LibraryKind.ANIME -> key == "anilist:$id" || key.startsWith("anilist:$id:")
    }
}
