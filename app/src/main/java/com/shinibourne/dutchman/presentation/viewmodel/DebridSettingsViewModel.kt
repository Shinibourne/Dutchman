package com.shinibourne.dutchman.presentation.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.shinibourne.dutchman.data.debrid.DebridException
import com.shinibourne.dutchman.data.debrid.DebridKeyCipher
import com.shinibourne.dutchman.data.debrid.DebridSession
import com.shinibourne.dutchman.data.debrid.DebridService
import com.shinibourne.dutchman.data.settings.SettingsStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The "Debrid" section of Settings. The saved key is never read back into the UI. */
class DebridSettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val settings = SettingsStore.get(application)

    private val config = settings.debridConfig.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val service: StateFlow<DebridService> =
        settings.debridConfig.map { it.service }.stateIn(viewModelScope, SharingStarted.Eagerly, DebridService.TORBOX)

    /** Whether the active service has a saved key. */
    val hasKey: StateFlow<Boolean> =
        settings.debridConfig.map { it.key != null }.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val enabled: StateFlow<Boolean> =
        settings.debridConfig.map { it.enabled }.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    private val _status = MutableStateFlow<String?>(null)

    /** The result of the last save or test. */
    val status: StateFlow<String?> = _status.asStateFlow()

    private var testJob: Job? = null

    fun select(service: DebridService) {
        testJob?.cancel()
        _status.value = null
        viewModelScope.launch {
            settings.setDebridService(service)
            DebridSession.reset()
        }
    }

    fun save(key: String) {
        val service = service.value
        testJob?.cancel()
        viewModelScope.launch {
            _status.value = try {
                val encrypted = withContext(Dispatchers.IO) { DebridKeyCipher.encrypt(key.trim()) }
                settings.saveDebridKey(service, encrypted)
                DebridSession.reset()
                "Key saved"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                "Couldn't save the key on this device"
            }
        }
    }

    /** Tests [typed], or the saved key when the field is empty. */
    fun test(typed: String) {
        val service = service.value
        val saved = config.value?.takeIf { it.service == service }?.key
        testJob?.cancel()
        testJob = viewModelScope.launch {
            _status.value = "Testing…"
            _status.value = try {
                val key = typed.trim().ifEmpty {
                    withContext(Dispatchers.IO) { saved?.let(DebridKeyCipher::decrypt) }
                }
                if (key == null) "Enter your ${service.label} key" else service.create(key).account().summary
            } catch (e: DebridException) {
                e.message
            }
        }
    }

    fun setEnabled(on: Boolean) {
        viewModelScope.launch { settings.setDebridEnabled(on) }
    }

    fun removeKey() {
        val service = service.value
        testJob?.cancel()
        viewModelScope.launch {
            settings.removeDebridKey(service)
            DebridSession.reset()
            _status.value = "Key removed"
        }
    }
}
