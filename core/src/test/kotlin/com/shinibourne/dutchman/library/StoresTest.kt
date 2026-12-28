package com.shinibourne.dutchman.library

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.shinibourne.dutchman.data.WatchedStore
import com.shinibourne.dutchman.data.library.LibraryKind
import com.shinibourne.dutchman.data.library.LibraryStore
import com.shinibourne.dutchman.data.library.StashEntry
import com.shinibourne.dutchman.data.playback.ResumeEntry
import com.shinibourne.dutchman.data.playback.ResumeStore
import com.shinibourne.dutchman.data.settings.SettingsStore
import com.shinibourne.dutchman.ui.player.PlayerMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue

/** The stores on real files, without Android. */
class StoresTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun open(name: String) =
        WatchedStore(PreferenceDataStoreFactory.create { File(folder.root, "$name.preferences_pb") })

    @Test
    fun resumePositionsAreWrittenAndCleared() = runBlocking {
        val store = ResumeStore(open("resume"))
        val entry = ResumeEntry(60_000, 600_000, "abc", 2)
        store.saveAsync("7:1:2", entry)
        withTimeout(10_000) { store.entries.first { it.isNotEmpty() } }
        assertEquals(entry, store.get("7:1:2"))
        store.clearAll()
        assertEquals(null, store.get("7:1:2"))
    }

    @Test
    fun theStashKeepsATitle() = runBlocking {
        val store = LibraryStore(open("library"), ResumeStore(open("resume")))
        val entry = StashEntry(LibraryKind.MOVIE, 7, "Sintel", null, 1L)
        store.toggleStashAsync(entry)
        assertEquals(listOf(entry), withTimeout(10_000) { store.stash.first { it.isNotEmpty() } })
    }

    @Test
    fun aSettingIsReadBack() = runBlocking {
        val store = SettingsStore(open("settings"))
        assertEquals(PlayerMode.AUTO, store.playerMode.first())
        store.setPlayerMode(PlayerMode.VLC_ONLY)
        assertEquals(PlayerMode.VLC_ONLY, store.playerMode.first())
    }

    /** A screen opens while something is being saved: it must not be left with the old list. See [WatchedStore]. */
    @Test
    fun aWriteDuringTheFirstReadIsSeen() = runBlocking {
        val errors = ConcurrentLinkedQueue<Throwable>()
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { _, e -> errors += e }
        try {
            repeat(200) { round ->
                val store = LibraryStore(open("library$round"), ResumeStore(open("resume$round")))
                val entry = StashEntry(LibraryKind.MOVIE, round, "Sintel", null, 1L)
                store.toggleStashAsync(entry)
                val seen = withTimeoutOrNull(5_000) { store.stash.first { it.isNotEmpty() } }
                assertEquals("round $round, on disk ${store.snapshot().stash}, errors $errors", listOf(entry), seen)
            }
        } finally {
            Thread.setDefaultUncaughtExceptionHandler(before)
        }
    }
}
