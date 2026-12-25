package com.shinibourne.dutchman.data.settings

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** The settings that are needed synchronously, kept current from the store since the process started. */
object LiveSettings {
    @Volatile
    var preferredQuality: QualityPreference = QualityPreference.AUTO
        private set

    @Volatile
    var warnOnMobileData: Boolean = true
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun start(context: Context) {
        val store = SettingsStore.get(context)
        scope.launch { store.preferredQuality.collect { preferredQuality = it } }
        scope.launch { store.warnOnMobileData.collect { warnOnMobileData = it } }
    }
}
