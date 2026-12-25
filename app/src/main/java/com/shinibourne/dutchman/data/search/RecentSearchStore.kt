package com.shinibourne.dutchman.data.search

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.recentSearchDataStore by preferencesDataStore(name = "recent_searches")

/** The last [RecentSearches.MAX] searches, as one JSON string in DataStore. Newest first. */
class RecentSearchStore private constructor(context: Context) {
    private val dataStore = context.applicationContext.recentSearchDataStore

    val recents: Flow<List<String>> = dataStore.data.map { RecentSearches.decode(it[KEY]) }

    suspend fun add(query: String) = update { RecentSearches.add(it, query) }

    suspend fun remove(query: String) = update { RecentSearches.remove(it, query) }

    suspend fun clear() {
        dataStore.edit { it.remove(KEY) }
    }

    private suspend fun update(change: (List<String>) -> List<String>) {
        dataStore.edit { prefs -> prefs[KEY] = RecentSearches.encode(change(RecentSearches.decode(prefs[KEY]))) }
    }

    companion object {
        private val KEY = stringPreferencesKey("recent_searches_json")

        @Volatile
        private var instance: RecentSearchStore? = null

        fun get(context: Context): RecentSearchStore =
            instance ?: synchronized(this) {
                instance ?: RecentSearchStore(context).also { instance = it }
            }
    }
}
