package com.shinibourne.dutchman.data.library

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.shinibourne.dutchman.data.backup.BackupDocument
import com.shinibourne.dutchman.data.backup.BackupMerge
import com.shinibourne.dutchman.data.backup.LibraryMerge
import com.shinibourne.dutchman.data.playback.EpisodeGuide
import com.shinibourne.dutchman.data.playback.ResumePolicy
import com.shinibourne.dutchman.data.playback.ResumeStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

private val Context.libraryDataStore by preferencesDataStore(name = "library")

/** "Your stash" and "Continue the voyage", one JSON string per list in DataStore. Both flows are newest first. */
class LibraryStore private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val dataStore = appContext.libraryDataStore
    private val writeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val stash: Flow<List<StashEntry>> = dataStore.data.map { LibraryCodec.decodeStash(it[STASH_KEY]) }

    val history: Flow<List<HistoryEntry>> = dataStore.data.map { LibraryCodec.decodeHistory(it[HISTORY_KEY]) }

    fun toggleStashAsync(entry: StashEntry) {
        writeScope.launch {
            dataStore.edit { prefs ->
                val updated = LibraryLogic.toggleStash(LibraryCodec.decodeStash(prefs[STASH_KEY]), entry)
                prefs[STASH_KEY] = LibraryCodec.encodeStash(updated)
            }
        }
    }

    /** Records what the player's resume decision did to [candidate]'s title. Writes outlive the player screen. */
    fun recordPlaybackAsync(
        decision: ResumePolicy.Decision,
        candidate: HistoryEntry,
        guide: EpisodeGuide? = null
    ) {
        if (decision == ResumePolicy.Decision.SKIP) return
        writeScope.launch {
            dataStore.edit { prefs ->
                val updated = LibraryLogic.applyPlayback(LibraryCodec.decodeHistory(prefs[HISTORY_KEY]), decision, candidate, guide)
                prefs[HISTORY_KEY] = LibraryCodec.encodeHistory(updated)
            }
        }
    }

    /** "Remove from Continue": drops the title from the history and every resume position saved for it. */
    fun removeFromContinueAsync(kind: LibraryKind, id: Int) {
        ResumeStore.get(appContext).clearWhereAsync { LibraryLogic.resumeKeyBelongs(it, kind, id) }
        writeScope.launch {
            dataStore.edit { prefs ->
                val updated = LibraryLogic.removeHistory(LibraryCodec.decodeHistory(prefs[HISTORY_KEY]), kind, id)
                prefs[HISTORY_KEY] = LibraryCodec.encodeHistory(updated)
            }
        }
    }

    /** Both lists as they are right now, for a backup export. */
    suspend fun snapshot(): LibraryDocument {
        val prefs = dataStore.data.first()
        return LibraryDocument(LibraryCodec.decodeStash(prefs[STASH_KEY]), LibraryCodec.decodeHistory(prefs[HISTORY_KEY]))
    }

    /** Backup import: merges [incoming] into the stash and history in one write; see [BackupMerge]. */
    suspend fun mergeBackup(incoming: BackupDocument): LibraryMerge {
        var merge: LibraryMerge? = null
        dataStore.edit { prefs ->
            val local = LibraryDocument(LibraryCodec.decodeStash(prefs[STASH_KEY]), LibraryCodec.decodeHistory(prefs[HISTORY_KEY]))
            val result = BackupMerge.mergeLibrary(local, incoming)
            prefs[STASH_KEY] = LibraryCodec.encodeStash(result.library.stash)
            prefs[HISTORY_KEY] = LibraryCodec.encodeHistory(result.library.history)
            merge = result
        }
        return checkNotNull(merge)
    }

    /** Settings, "Clear watch history": empties the history only; the stash stays. Resume positions are cleared separately. */
    suspend fun clearHistory() {
        dataStore.edit { it.remove(HISTORY_KEY) }
    }

    companion object {
        private val STASH_KEY = stringPreferencesKey("stash_json")
        private val HISTORY_KEY = stringPreferencesKey("history_json")

        @Volatile
        private var instance: LibraryStore? = null

        fun get(context: Context): LibraryStore =
            instance ?: synchronized(this) {
                instance ?: LibraryStore(context).also { instance = it }
            }
    }
}
