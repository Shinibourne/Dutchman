package com.shinibourne.dutchman.data.backup

import com.shinibourne.dutchman.data.AppStores

/** What this device has, and adding what another one has; for backup files and transfers. */
object Backup {
    suspend fun snapshot(): BackupDocument {
        val lists = AppStores.library.snapshot()
        return BackupDocument(System.currentTimeMillis(), lists.stash, lists.history, AppStores.resume.snapshot())
    }

    /** Nothing here is removed; see [BackupMerge]. */
    suspend fun merge(incoming: BackupDocument): ImportCounts {
        val merged = AppStores.library.mergeBackup(incoming)
        val positions = AppStores.resume.mergeBackup(incoming.resume, merged.watchedLater)
        return ImportCounts(merged.bookmarks, merged.titles, positions)
    }
}
