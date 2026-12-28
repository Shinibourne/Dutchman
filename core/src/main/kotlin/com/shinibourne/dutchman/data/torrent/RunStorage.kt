package com.shinibourne.dutchman.data.torrent

import java.io.File
import java.util.UUID

/**
 * Each engine run saves into its own `torrents/<runId>` directory, so a new run never shares files with a previous
 * run that is still shutting down in the background.
 */
object RunStorage {
    fun newRunId(): String = UUID.randomUUID().toString()

    fun runDir(root: File, runId: String): File = File(root, runId)

    /**
     * Entries under [root] other than [keepRunId]: finished runs, runs whose shutdown never completed (process
     * killed) and files from the old flat layout. Cheap (one directory listing); take it when a run starts, so a
     * run started later can never end up in an earlier run's list.
     */
    fun staleEntries(root: File, keepRunId: String): List<File> =
        root.listFiles()?.filter { it.name != keepRunId }.orEmpty()

    /** Deletes [entries] recursively. Blocking; call from a background thread. Returns how many were removed. */
    fun deleteAll(entries: List<File>): Int = entries.count { it.deleteRecursively() }
}
