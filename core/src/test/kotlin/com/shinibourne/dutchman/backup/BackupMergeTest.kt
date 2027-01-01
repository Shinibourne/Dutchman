package com.shinibourne.dutchman.backup

import com.shinibourne.dutchman.data.backup.BackupCodec
import com.shinibourne.dutchman.data.backup.BackupDocument
import com.shinibourne.dutchman.data.backup.BackupMerge
import com.shinibourne.dutchman.data.backup.BackupParseResult
import com.shinibourne.dutchman.data.backup.ImportCounts
import com.shinibourne.dutchman.data.library.HistoryEntry
import com.shinibourne.dutchman.data.library.LibraryDocument
import com.shinibourne.dutchman.data.library.LibraryKind
import com.shinibourne.dutchman.data.library.LibraryLogic
import com.shinibourne.dutchman.data.library.StashEntry
import com.shinibourne.dutchman.data.playback.ResumeEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupMergeTest {
    private fun stash(id: Int, at: Long, kind: LibraryKind = LibraryKind.MOVIE, title: String = "Title $id") =
        StashEntry(kind, id, title, null, at)

    private fun history(id: Int, at: Long, kind: LibraryKind = LibraryKind.MOVIE, position: Long = 60_000, title: String = "Title $id") =
        HistoryEntry(kind, id, title, null, null, null, position, 600_000, at)

    private fun resume(position: Long, hash: String = "h") = ResumeEntry(position, 600_000, hash, 0)

    private fun backup(
        stash: List<StashEntry> = emptyList(),
        history: List<HistoryEntry> = emptyList(),
        resume: Map<String, ResumeEntry> = emptyMap()
    ) = BackupDocument(1, stash, history, resume)

    // --- stash ---

    @Test
    fun stashIsTheUnionOfBothSides() {
        val merged = BackupMerge.mergeStash(listOf(stash(1, 100)), listOf(stash(2, 200)))
        assertEquals(listOf(2, 1), merged.map { it.id })
    }

    @Test
    fun stashKeepsTheNewerAddedAtFromEitherSide() {
        val localNewer = BackupMerge.mergeStash(listOf(stash(1, 500, title = "local")), listOf(stash(1, 100, title = "backup")))
        assertEquals(listOf(stash(1, 500, title = "local")), localNewer)

        val backupNewer = BackupMerge.mergeStash(listOf(stash(1, 100, title = "local")), listOf(stash(1, 500, title = "backup")))
        assertEquals(listOf(stash(1, 500, title = "backup")), backupNewer)
    }

    @Test
    fun stashTieKeepsTheLocalEntry() {
        val merged = BackupMerge.mergeStash(listOf(stash(1, 100, title = "local")), listOf(stash(1, 100, title = "backup")))
        assertEquals("local", merged.single().title)
    }

    @Test
    fun stashSameIdWithDifferentKindAreDifferentTitles() {
        val merged = BackupMerge.mergeStash(
            listOf(stash(7, 100, LibraryKind.MOVIE)), listOf(stash(7, 200, LibraryKind.TV), stash(7, 300, LibraryKind.ANIME))
        )
        assertEquals(listOf(LibraryKind.ANIME, LibraryKind.TV, LibraryKind.MOVIE), merged.map { it.kind })
    }

    @Test
    fun stashDuplicatesInsideTheBackupCollapseToTheNewest() {
        val merged = BackupMerge.mergeStash(emptyList(), listOf(stash(1, 100, title = "old"), stash(1, 300, title = "new")))
        assertEquals(listOf(stash(1, 300, title = "new")), merged)
    }

    @Test
    fun stashEndsNewestFirst() {
        val merged = BackupMerge.mergeStash(listOf(stash(1, 100), stash(3, 300)), listOf(stash(2, 200), stash(4, 400)))
        assertEquals(listOf(4, 3, 2, 1), merged.map { it.id })
    }

    // --- resume positions ---

    @Test
    fun thePositionOfWhereItWasWatchedLastCounts() {
        val here = LibraryDocument(emptyList(), listOf(history(1, 100), history(2, 900)))
        val there = backup(
            history = listOf(history(1, 500), history(2, 800)),
            resume = mapOf("1" to resume(50_000), "2" to resume(50_000), "3" to resume(50_000))
        )
        val merged = BackupMerge.merge(here, mapOf("1" to resume(10_000), "2" to resume(10_000)), there)
        assertEquals(listOf(50_000L, 10_000L, 50_000L), listOf("1", "2", "3").map { merged.resume.getValue(it).positionMs })
    }

    @Test
    fun anEpisodeHasTheKeyItIsSavedUnder() {
        fun key(kind: LibraryKind, season: Int?, episode: Int?) = history(7, 1, kind).copy(season = season, episode = episode).resumeKey
        assertEquals("7", key(LibraryKind.MOVIE, null, null))
        assertEquals("7:2:5", key(LibraryKind.TV, 2, 5))
        assertEquals("anilist:7:5", key(LibraryKind.ANIME, null, 5))
        assertEquals("anilist:7", key(LibraryKind.ANIME, null, null))
    }

    // --- history ---

    @Test
    fun historyKeepsTheNewerUpdatedAtFromEitherSide() {
        val localNewer = BackupMerge.mergeHistory(listOf(history(1, 500, position = 1)), listOf(history(1, 100, position = 2)))
        assertEquals(listOf(history(1, 500, position = 1)), localNewer)

        val backupNewer = BackupMerge.mergeHistory(listOf(history(1, 100, position = 1)), listOf(history(1, 500, position = 2)))
        assertEquals(listOf(history(1, 500, position = 2)), backupNewer)
    }

    @Test
    fun historyTieKeepsTheLocalEntry() {
        val merged = BackupMerge.mergeHistory(listOf(history(1, 100, position = 1)), listOf(history(1, 100, position = 2)))
        assertEquals(1L, merged.single().positionMs)
    }

    @Test
    fun historyIsOneEntryPerKindAndIdNewestFirst() {
        val merged = BackupMerge.mergeHistory(
            listOf(history(1, 100, LibraryKind.MOVIE), history(1, 300, LibraryKind.TV)),
            listOf(history(1, 200, LibraryKind.MOVIE), history(2, 400))
        )
        assertEquals(listOf(2 to 400L, 1 to 300L, 1 to 200L), merged.map { it.id to it.updatedAt })
        assertEquals(listOf(LibraryKind.MOVIE, LibraryKind.TV, LibraryKind.MOVIE), merged.map { it.kind })
    }

    @Test
    fun historyIsCappedAtFiftyKeepingTheNewest() {
        val local = (1..40).map { history(it, it.toLong()) }
        val incoming = (41..80).map { history(it, it.toLong()) }
        val merged = BackupMerge.mergeHistory(local, incoming)
        assertEquals(50, LibraryLogic.HISTORY_CAP)
        assertEquals(50, merged.size)
        assertEquals((80 downTo 31).toList(), merged.map { it.id })
    }

    @Test
    fun historyCapAppliesAfterTheNewerEntryIsChosen() {
        // 50 local entries; the backup holds a newer entry for the oldest local title and one older new title.
        val local = (1..50).map { history(it, 1000L + it) }
        val incoming = listOf(history(1, 5000, position = 9), history(99, 10))
        val merged = BackupMerge.mergeHistory(local, incoming)
        assertEquals(50, merged.size)
        assertEquals(1, merged.first().id)
        assertEquals(9L, merged.first().positionMs)
        assertTrue(merged.none { it.id == 99 })
    }

    @Test
    fun historyCapIsConfigurable() {
        val merged = BackupMerge.mergeHistory(listOf(history(1, 1)), listOf(history(2, 2), history(3, 3)), cap = 2)
        assertEquals(listOf(3, 2), merged.map { it.id })
    }

    // --- resume ---

    @Test
    fun resumeAddsKeysTheDeviceLacks() {
        val merged = BackupMerge.mergeResume(mapOf("1" to resume(10)), mapOf("2" to resume(20)))
        assertEquals(mapOf("1" to resume(10), "2" to resume(20)), merged)
    }

    @Test
    fun resumeKeepsTheLocalEntryWhenBothExist() {
        val merged = BackupMerge.mergeResume(
            mapOf("1" to resume(10, "local")), mapOf("1" to resume(99_000, "backup"), "2" to resume(20))
        )
        assertEquals(resume(10, "local"), merged["1"])
        assertEquals(2, merged.size)
    }

    // --- whole merge ---

    @Test
    fun importNeverRemovesLocalEntries() {
        val local = LibraryDocument(listOf(stash(1, 100)), listOf(history(1, 100)))
        val result = BackupMerge.merge(local, mapOf("1" to resume(10)), backup())
        assertEquals(local, result.library)
        assertEquals(mapOf("1" to resume(10)), result.resume)
        assertEquals(ImportCounts(0, 0, 0), result.counts)
    }

    @Test
    fun importIntoAnEmptyDeviceTakesEverything() {
        val incoming = backup(listOf(stash(1, 100), stash(2, 200)), listOf(history(3, 300)), mapOf("603" to resume(5), "9" to resume(6)))
        val result = BackupMerge.merge(LibraryDocument(emptyList(), emptyList()), emptyMap(), incoming)
        assertEquals(listOf(2, 1), result.library.stash.map { it.id })
        assertEquals(listOf(3), result.library.history.map { it.id })
        assertEquals(setOf("603", "9"), result.resume.keys)
        assertEquals(ImportCounts(2, 1, 2), result.counts)
        assertEquals("Imported 2 bookmarks, 1 titles, 2 positions", result.counts.summary)
    }

    @Test
    fun countsCoverOnlyWhatChanged() {
        val local = LibraryDocument(
            listOf(stash(1, 100), stash(2, 500)),
            listOf(history(1, 100), history(2, 500))
        )
        val incoming = backup(
            stash = listOf(stash(1, 100), stash(2, 100), stash(3, 300)), // same, older, new
            history = listOf(history(1, 700), history(2, 100), history(3, 300)), // newer, older, new
            resume = mapOf("a" to resume(1), "b" to resume(2))
        )
        val result = BackupMerge.merge(local, mapOf("a" to resume(50)), incoming)
        assertEquals(ImportCounts(bookmarks = 1, titles = 2, positions = 1), result.counts)
    }

    @Test
    fun anImportedHistoryEntryDroppedByTheCapIsNotCounted() {
        val local = LibraryDocument(emptyList(), (1..50).map { history(it, 1000L + it) })
        val result = BackupMerge.merge(local, emptyMap(), backup(history = listOf(history(99, 10))))
        assertEquals(0, result.counts.titles)
        assertEquals(local.history.sortedByDescending { it.updatedAt }, result.library.history)
    }

    @Test
    fun importingTheSameBackupTwiceChangesNothingTheSecondTime() {
        val incoming = backup(listOf(stash(1, 100)), listOf(history(2, 200)), mapOf("k" to resume(5)))
        val first = BackupMerge.merge(LibraryDocument(listOf(stash(9, 900)), emptyList()), emptyMap(), incoming)
        val second = BackupMerge.merge(first.library, first.resume, incoming)
        assertEquals(first.library, second.library)
        assertEquals(first.resume, second.resume)
        assertEquals(ImportCounts(0, 0, 0), second.counts)
    }

    @Test
    fun exportThenImportOnAnotherDeviceReproducesTheLists() {
        val source = backup(
            listOf(stash(2, 200, LibraryKind.TV), stash(1, 100)),
            listOf(history(3, 300), history(4, 400, LibraryKind.ANIME)),
            mapOf("603" to resume(5))
        )
        val decoded = (BackupCodec.decode(BackupCodec.encode(source)) as BackupParseResult.Ok).document
        val result = BackupMerge.merge(LibraryDocument(emptyList(), emptyList()), emptyMap(), decoded)
        assertEquals(source.stash, result.library.stash)
        assertEquals(source.history.sortedByDescending { it.updatedAt }, result.library.history)
        assertEquals(source.resume, result.resume)
    }
}
