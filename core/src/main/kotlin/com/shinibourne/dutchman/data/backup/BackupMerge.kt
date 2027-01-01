package com.shinibourne.dutchman.data.backup

import com.shinibourne.dutchman.data.library.HistoryEntry
import com.shinibourne.dutchman.data.library.LibraryDocument
import com.shinibourne.dutchman.data.library.LibraryLogic
import com.shinibourne.dutchman.data.library.StashEntry
import com.shinibourne.dutchman.data.playback.ResumeEntry

/** The merged stash and history, and how many entries of each the import added or replaced. */
data class LibraryMerge(
    val library: LibraryDocument,
    val bookmarks: Int,
    val titles: Int,
    /** What was watched later on the other side, as resume keys: its position counts there. */
    val watchedLater: Set<String> = emptySet()
)

/** What the stores hold after an import, and what it changed. */
data class MergeResult(
    val library: LibraryDocument,
    val resume: Map<String, ResumeEntry>,
    val counts: ImportCounts
)

/**
 * How a backup is merged into what the device already has. Import never replaces and never removes: every local
 * entry survives except where the backup holds a newer one for the same title.
 */
object BackupMerge {
    /** Union by (kind, id); the entry with the newer `addedAt` wins, the local one on a tie. Newest first. */
    fun mergeStash(local: List<StashEntry>, incoming: List<StashEntry>): List<StashEntry> =
        newest(local + incoming, { it.kind to it.id }, { it.addedAt })
            .sortedByDescending { it.addedAt }

    /** One entry per (kind, id), the newer `updatedAt` wins (local on a tie); newest first, then the newest [cap]. */
    fun mergeHistory(
        local: List<HistoryEntry>,
        incoming: List<HistoryEntry>,
        cap: Int = LibraryLogic.HISTORY_CAP
    ): List<HistoryEntry> =
        newest(local + incoming, { it.kind to it.id }, { it.updatedAt })
            .sortedByDescending { it.updatedAt }
            .take(cap)

    /** Adds the keys the device lacks; where both sides have a key, the local entry stays unless it is in [watchedLater]. */
    fun mergeResume(
        local: Map<String, ResumeEntry>,
        incoming: Map<String, ResumeEntry>,
        watchedLater: Set<String> = emptySet()
    ): Map<String, ResumeEntry> = incoming + local + incoming.filterKeys { it in watchedLater }

    /** Resume entries carry no date, but the history says when each title was last watched, and which episode. */
    fun watchedLater(local: List<HistoryEntry>, incoming: List<HistoryEntry>): Set<String> {
        val here = local.associateBy { it.kind to it.id }
        return incoming.filter { it.updatedAt > (here[it.kind to it.id]?.updatedAt ?: 0L) }.mapTo(HashSet()) { it.resumeKey }
    }

    /**
     * The stash and history after the import. The counts are the entries that are new or replaced a local one; an
     * imported history entry that the cap pushed out again is not counted.
     */
    fun mergeLibrary(local: LibraryDocument, incoming: BackupDocument): LibraryMerge {
        val stash = mergeStash(local.stash, incoming.stash)
        val history = mergeHistory(local.history, incoming.history)
        return LibraryMerge(
            library = LibraryDocument(stash, history),
            bookmarks = stash.count { it !in local.stash },
            titles = history.count { it !in local.history },
            watchedLater = watchedLater(local.history, incoming.history)
        )
    }

    /** Both parts together: the library and resume results, with the counts the user is shown. */
    fun merge(local: LibraryDocument, localResume: Map<String, ResumeEntry>, incoming: BackupDocument): MergeResult {
        val library = mergeLibrary(local, incoming)
        val resume = mergeResume(localResume, incoming.resume, library.watchedLater)
        val positions = resume.keys.count { it !in localResume }
        return MergeResult(library.library, resume, ImportCounts(library.bookmarks, library.titles, positions))
    }

    /** Keeps one item per key: the one with the greatest [stamp]; the first seen on a tie. */
    private fun <T, K> newest(items: List<T>, key: (T) -> K, stamp: (T) -> Long): List<T> {
        val best = LinkedHashMap<K, T>()
        for (item in items) {
            val k = key(item)
            val current = best[k]
            if (current == null || stamp(item) > stamp(current)) best[k] = item
        }
        return best.values.toList()
    }
}
