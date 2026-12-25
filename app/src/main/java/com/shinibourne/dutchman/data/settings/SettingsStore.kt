package com.shinibourne.dutchman.data.settings

import com.shinibourne.dutchman.data.debrid.DebridConfig
import com.shinibourne.dutchman.data.debrid.DebridPrefs
import com.shinibourne.dutchman.data.debrid.DebridService
import kotlinx.coroutines.flow.distinctUntilChanged
import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.shinibourne.dutchman.ui.player.PlayerMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

data class UpdateState(val enabled: Boolean, val lastCheckMs: Long, val dismissedVersion: String?)

/** The user's settings, in DataStore. The only secret is stored encrypted; a backup never reads from here. */
class SettingsStore private constructor(context: Context) {
    private val dataStore = context.applicationContext.settingsDataStore

    /** The "Default player" choice; [PlayerMode.AUTO] until one is made. */
    val playerMode: Flow<PlayerMode> = dataStore.data.map { PlayerMode.fromStored(it[PLAYER_MODE_KEY]) }

    suspend fun setPlayerMode(mode: PlayerMode) {
        dataStore.edit { it[PLAYER_MODE_KEY] = mode.name }
    }

    /** "Autoplay next episode": on until turned off. */
    val autoplayNext: Flow<Boolean> = dataStore.data.map { it[AUTOPLAY_NEXT_KEY] ?: true }

    suspend fun setAutoplayNext(on: Boolean) {
        dataStore.edit { it[AUTOPLAY_NEXT_KEY] = on }
    }

    val preferredQuality: Flow<QualityPreference> =
        dataStore.data.map { QualityPreference.fromStored(it[QUALITY_KEY]) }

    suspend fun setPreferredQuality(quality: QualityPreference) {
        dataStore.edit { it[QUALITY_KEY] = quality.name }
    }

    val languagePrefs: Flow<LanguagePrefs> = dataStore.data.map {
        LanguagePrefs(AppLanguage.fromCode(it[AUDIO_LANGUAGE_KEY]), SubtitleChoice.fromStored(it[SUBTITLE_LANGUAGE_KEY]))
    }.distinctUntilChanged()

    /** Null is "Original". */
    suspend fun setAudioLanguage(language: AppLanguage?) {
        dataStore.edit { it[AUDIO_LANGUAGE_KEY] = language?.code ?: ORIGINAL_AUDIO }
    }

    suspend fun setSubtitleLanguage(choice: SubtitleChoice) {
        dataStore.edit { it[SUBTITLE_LANGUAGE_KEY] = choice.stored }
    }

    /** "Warn on mobile data": on until turned off. */
    val warnOnMobileData: Flow<Boolean> = dataStore.data.map { it[WARN_MOBILE_KEY] ?: true }

    suspend fun setWarnOnMobileData(on: Boolean) {
        dataStore.edit { it[WARN_MOBILE_KEY] = on }
    }

    /** The active debrid service, its key as ciphertext (see `DebridKeyCipher`) and whether it is used. */
    val debridConfig: Flow<DebridConfig> = dataStore.data.map(DebridPrefs::read).distinctUntilChanged()

    suspend fun setDebridService(service: DebridService) {
        dataStore.edit { DebridPrefs.select(it, service) }
    }

    suspend fun saveDebridKey(service: DebridService, ciphertext: String) {
        dataStore.edit { DebridPrefs.saveKey(it, service, ciphertext) }
    }

    suspend fun removeDebridKey(service: DebridService) {
        dataStore.edit { DebridPrefs.removeKey(it, service) }
    }

    suspend fun setDebridEnabled(on: Boolean) {
        dataStore.edit { DebridPrefs.setEnabled(it, on) }
    }

    /** "Check for updates" (on until turned off), when the last check ran and the version answered with "Later". */
    val updateState: Flow<UpdateState> = dataStore.data.map {
        UpdateState(it[UPDATE_CHECK_KEY] ?: true, it[UPDATE_LAST_KEY] ?: 0L, it[UPDATE_DISMISSED_KEY])
    }.distinctUntilChanged()

    suspend fun setUpdateCheck(on: Boolean) {
        dataStore.edit { it[UPDATE_CHECK_KEY] = on }
    }

    suspend fun setUpdateChecked(atMs: Long) {
        dataStore.edit { it[UPDATE_LAST_KEY] = atMs }
    }

    suspend fun setUpdateDismissed(version: String) {
        dataStore.edit { it[UPDATE_DISMISSED_KEY] = version }
    }

    companion object {
        private val UPDATE_CHECK_KEY = booleanPreferencesKey("update_check")
        private val UPDATE_LAST_KEY = longPreferencesKey("update_last_check")
        private val UPDATE_DISMISSED_KEY = stringPreferencesKey("update_dismissed")
        private val PLAYER_MODE_KEY = stringPreferencesKey("player_mode")
        private val AUTOPLAY_NEXT_KEY = booleanPreferencesKey("autoplay_next")

        private val QUALITY_KEY = stringPreferencesKey("preferred_quality")
        private val AUDIO_LANGUAGE_KEY = stringPreferencesKey("audio_language")
        private val SUBTITLE_LANGUAGE_KEY = stringPreferencesKey("subtitle_language")
        private val WARN_MOBILE_KEY = booleanPreferencesKey("warn_mobile_data")
        private const val ORIGINAL_AUDIO = "original"

        @Volatile
        private var instance: SettingsStore? = null

        fun get(context: Context): SettingsStore =
            instance ?: synchronized(this) {
                instance ?: SettingsStore(context).also { instance = it }
            }
    }
}
