package com.shinibourne.dutchman.data.backup

import com.shinibourne.dutchman.data.library.HistoryEntry
import com.shinibourne.dutchman.data.library.LibraryDocument
import com.shinibourne.dutchman.data.library.StashEntry
import com.shinibourne.dutchman.data.playback.ResumeEntry
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * One backup file: the stash, the watch history and the resume positions. Holds nothing else, so no API key, debrid
 * key or other secret can end up in an export.
 */
data class BackupDocument(
    val exportedAt: Long,
    val stash: List<StashEntry>,
    val history: List<HistoryEntry>,
    /** Resume entries by item key (see `PlaybackItem.key`). */
    val resume: Map<String, ResumeEntry>
) {
    val library: LibraryDocument get() = LibraryDocument(stash, history)
}

enum class RejectReason { MALFORMED, WRONG_APP, UNSUPPORTED_FORMAT }

sealed interface BackupParseResult {
    data class Ok(val document: BackupDocument) : BackupParseResult

    /** Nothing has been read into the app; [message] is shown to the user as is. */
    data class Rejected(val reason: RejectReason, val message: String) : BackupParseResult
}

/** What an import changed locally; [summary] is the text shown afterwards. */
data class ImportCounts(val bookmarks: Int, val titles: Int, val positions: Int) {
    val summary: String get() = "Imported $bookmarks bookmarks, $titles titles, $positions positions"

    /** The same after a transfer. */
    val transferred: String
        get() {
            val parts = listOfNotNull(
                bookmarks.takeIf { it > 0 }?.let { "$it for your stash" },
                titles.takeIf { it > 0 }?.let { "$it in Continue the voyage" },
                positions.takeIf { it > 0 }?.let { if (it == 1) "1 resume position" else "$it resume positions" }
            )
            return if (parts.isEmpty()) "Nothing new for this device." else "New here: ${parts.joinToString(", ")}."
        }
}

object BackupFormat {
    const val APP = "dutchman"
    const val FORMAT = 1

    /** Larger files are refused before they are read into memory. */
    const val MAX_IMPORT_BYTES = 16 * 1024 * 1024

    const val MESSAGE_MALFORMED = "This file is not a valid backup. It is damaged or not JSON."
    const val MESSAGE_WRONG_APP = "This file is not a Dutchman backup."
    const val MESSAGE_TOO_LARGE = "This file is too large to be a backup."

    fun unsupportedFormatMessage(format: String): String =
        "This backup uses format $format, which this version of Dutchman cannot read. Update the app and try again."

    /** `dutchman-backup-YYYY-MM-DD.json` for the day of [nowMs] in [zone]. */
    fun defaultFileName(nowMs: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val format = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)
        format.timeZone = zone
        return "$APP-backup-${format.format(Date(nowMs))}.json"
    }
}
