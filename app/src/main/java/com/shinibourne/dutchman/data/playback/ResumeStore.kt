package com.shinibourne.dutchman.data.playback

import com.shinibourne.dutchman.data.backup.BackupMerge
import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private val Context.resumeDataStore by preferencesDataStore(name = "playback_resume")

/** Last playback position per item, in DataStore. Writes outlive the player screen that requested them. */
class ResumeStore private constructor(context: Context) {
    private val dataStore = context.applicationContext.resumeDataStore
    private val writeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun get(key: String): ResumeEntry? =
        dataStore.data.first()[prefKey(key)]?.let(ResumeEntry::decode)

    /** Every saved entry by item key; emits again after each save or clear. */
    val entries: Flow<Map<String, ResumeEntry>> = dataStore.data.map { readEntries(it) }

    /** Every saved entry right now, for a backup export. */
    suspend fun snapshot(): Map<String, ResumeEntry> = entries.first()

    /**
     * Backup import: adds the entries whose key is missing and keeps every existing one. Returns how many were added.
     */
    suspend fun mergeBackup(incoming: Map<String, ResumeEntry>): Int {
        var added = 0
        dataStore.edit { prefs ->
            val local = readEntries(prefs)
            val merged = BackupMerge.mergeResume(local, incoming)
            for ((key, entry) in merged) {
                if (key in local) continue
                prefs[prefKey(key)] = entry.encode()
                added++
            }
        }
        return added
    }

    /** Clears every saved position (Settings, "Clear watch history"). */
    suspend fun clearAll() {
        dataStore.edit { prefs ->
            prefs.asMap().keys.filter { it.name.startsWith(PREFIX) }.forEach { prefs.remove(it) }
        }
    }

    fun saveAsync(key: String, entry: ResumeEntry) {
        writeScope.launch { dataStore.edit { it[prefKey(key)] = entry.encode() } }
    }

    fun clearAsync(key: String) {
        writeScope.launch { dataStore.edit { it.remove(prefKey(key)) } }
    }

    /** Clears every entry whose item key satisfies [matches]. */
    fun clearWhereAsync(matches: (String) -> Boolean) {
        writeScope.launch {
            dataStore.edit { prefs ->
                prefs.asMap().keys
                    .filter { it.name.startsWith(PREFIX) && matches(it.name.removePrefix(PREFIX)) }
                    .forEach { prefs.remove(it) }
            }
        }
    }

    private fun readEntries(prefs: Preferences): Map<String, ResumeEntry> =
        prefs.asMap().entries.mapNotNull { (key, value) ->
            if (!key.name.startsWith(PREFIX)) return@mapNotNull null
            val entry = (value as? String)?.let(ResumeEntry::decode) ?: return@mapNotNull null
            key.name.removePrefix(PREFIX) to entry
        }.toMap()

    private fun prefKey(key: String) = stringPreferencesKey("$PREFIX$key")

    companion object {
        private const val PREFIX = "resume:"

        @Volatile
        private var instance: ResumeStore? = null

        fun get(context: Context): ResumeStore =
            instance ?: synchronized(this) {
                instance ?: ResumeStore(context).also { instance = it }
            }
    }
}
