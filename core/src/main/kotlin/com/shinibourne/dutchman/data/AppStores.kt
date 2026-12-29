package com.shinibourne.dutchman.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.shinibourne.dutchman.data.asia.KeywordCache
import com.shinibourne.dutchman.data.library.LibraryStore
import com.shinibourne.dutchman.data.playback.ResumeStore
import com.shinibourne.dutchman.data.search.RecentSearchStore
import com.shinibourne.dutchman.data.settings.SettingsStore

/** Everything the app keeps between runs. The app decides where the files are; the names must never change. */
object AppStores {
    /** Opens the file for a name. Set once, before anything else starts, and called once per name. */
    lateinit var open: (name: String) -> DataStore<Preferences>

    /** The one thing kept outside those files. */
    lateinit var keywords: KeywordCache

    val settings: SettingsStore by lazy { SettingsStore(file("settings")) }
    val resume: ResumeStore by lazy { ResumeStore(file("playback_resume")) }
    val library: LibraryStore by lazy { LibraryStore(file("library"), resume) }
    val recentSearches: RecentSearchStore by lazy { RecentSearchStore(file("recent_searches")) }

    private fun file(name: String) = WatchedStore(open(name))
}
