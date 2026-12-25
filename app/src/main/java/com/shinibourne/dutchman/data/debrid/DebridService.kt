package com.shinibourne.dutchman.data.debrid

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey

/** The services the app can use; one is active at a time. */
enum class DebridService(
    val id: String,
    val label: String,
    val keyHelp: String,
    /** Built from the API docs only, never run against a real account. */
    val untested: Boolean
) {
    TORBOX("torbox", "TorBox", "Get the key at torbox.app/settings", false),
    PREMIUMIZE("premiumize", "Premiumize", "Get the key at premiumize.me/account", true);

    fun create(apiKey: String): DebridProvider = when (this) {
        TORBOX -> TorBoxProvider(apiKey)
        PREMIUMIZE -> PremiumizeProvider(apiKey)
    }
}

/** The active [service] and its saved key (ciphertext). */
data class DebridConfig(val enabled: Boolean, val service: DebridService, val key: String?)

/** How the debrid settings are stored. TorBox keeps the key name it had before there was a choice. */
object DebridPrefs {
    private val PROVIDER = stringPreferencesKey("debrid_provider")
    private val ENABLED = booleanPreferencesKey("debrid_enabled")

    private fun keyOf(service: DebridService) = stringPreferencesKey(
        if (service == DebridService.TORBOX) "debrid_key" else "debrid_key_${service.id}"
    )

    fun read(prefs: Preferences): DebridConfig {
        val service = DebridService.entries.firstOrNull { it.id == prefs[PROVIDER] } ?: DebridService.TORBOX
        return DebridConfig(prefs[ENABLED] ?: true, service, prefs[keyOf(service)])
    }

    fun select(prefs: MutablePreferences, service: DebridService) {
        prefs[PROVIDER] = service.id
    }

    /** Saves [service]'s key and turns debrid on. */
    fun saveKey(prefs: MutablePreferences, service: DebridService, ciphertext: String) {
        prefs[keyOf(service)] = ciphertext
        prefs[ENABLED] = true
    }

    fun removeKey(prefs: MutablePreferences, service: DebridService) {
        prefs.remove(keyOf(service))
    }

    fun setEnabled(prefs: MutablePreferences, on: Boolean) {
        prefs[ENABLED] = on
    }
}
