package com.shinibourne.dutchman.presentation.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.shinibourne.dutchman.data.backup.BackupCodec
import com.shinibourne.dutchman.data.backup.BackupDocument
import com.shinibourne.dutchman.data.backup.BackupFormat
import com.shinibourne.dutchman.data.backup.BackupParseResult
import com.shinibourne.dutchman.data.backup.ImportCounts
import com.shinibourne.dutchman.data.library.LibraryStore
import com.shinibourne.dutchman.data.logs.LogExport
import com.shinibourne.dutchman.data.playback.ResumeStore
import com.shinibourne.dutchman.data.settings.AppLanguage
import com.shinibourne.dutchman.data.settings.CacheStorage
import com.shinibourne.dutchman.data.settings.LanguagePrefs
import com.shinibourne.dutchman.data.settings.QualityPreference
import com.shinibourne.dutchman.data.settings.SubtitleChoice
import com.shinibourne.dutchman.data.settings.SettingsStore
import com.shinibourne.dutchman.data.torrent.TorrentEngine
import com.shinibourne.dutchman.data.update.UpdateChecker
import com.shinibourne.dutchman.data.update.UpdateResult
import com.shinibourne.dutchman.ui.player.PlayerMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException

/** "Captain's quarters": the default player, storage clean-up and backup export/import. */
class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application
    private val settings = SettingsStore.get(app)
    private val library = LibraryStore.get(app)
    private val resume = ResumeStore.get(app)
    private val cacheRoot = CacheStorage.torrentRoot(app.cacheDir)

    val playerMode: StateFlow<PlayerMode> =
        settings.playerMode.stateIn(viewModelScope, SharingStarted.Eagerly, PlayerMode.AUTO)

    val autoplayNext: StateFlow<Boolean> =
        settings.autoplayNext.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    val preferredQuality: StateFlow<QualityPreference> =
        settings.preferredQuality.stateIn(viewModelScope, SharingStarted.Eagerly, QualityPreference.AUTO)

    val languages: StateFlow<LanguagePrefs> =
        settings.languagePrefs.stateIn(viewModelScope, SharingStarted.Eagerly, LanguagePrefs())

    val warnOnMobileData: StateFlow<Boolean> =
        settings.warnOnMobileData.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    /** True while a stream is starting or running: the cache can't be cleared then. */
    val streaming: StateFlow<Boolean> = TorrentEngine.status
        .map { !CacheStorage.canClear(it) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, !CacheStorage.canClear(TorrentEngine.status.value))

    private val _cacheBytes = MutableStateFlow<Long?>(null)

    /** Bytes the torrent cache holds; null until measured. */
    val cacheBytes: StateFlow<Long?> = _cacheBytes.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)

    /** One-off results for a snackbar. */
    val messages: Flow<String> = _messages.receiveAsFlow()

    init {
        refreshCache()
    }

    fun setPlayerMode(mode: PlayerMode) {
        viewModelScope.launch { settings.setPlayerMode(mode) }
    }

    fun setAutoplayNext(on: Boolean) {
        viewModelScope.launch { settings.setAutoplayNext(on) }
    }

    fun setPreferredQuality(quality: QualityPreference) {
        viewModelScope.launch { settings.setPreferredQuality(quality) }
    }

    fun setAudioLanguage(language: AppLanguage?) {
        viewModelScope.launch { settings.setAudioLanguage(language) }
    }

    fun setSubtitleLanguage(choice: SubtitleChoice) {
        viewModelScope.launch { settings.setSubtitleLanguage(choice) }
    }

    fun setWarnOnMobileData(on: Boolean) {
        viewModelScope.launch { settings.setWarnOnMobileData(on) }
    }

    val checkUpdates: StateFlow<Boolean> =
        settings.updateState.map { it.enabled }.stateIn(viewModelScope, SharingStarted.Eagerly, true)

    private val _checkingUpdate = MutableStateFlow(false)
    val checkingUpdate: StateFlow<Boolean> = _checkingUpdate.asStateFlow()

    fun setCheckUpdates(on: Boolean) {
        viewModelScope.launch { settings.setUpdateCheck(on) }
    }

    /** An update opens the same dialog as the daily check. */
    fun checkForUpdate(backupOnly: Boolean = false) {
        if (_checkingUpdate.value) return
        _checkingUpdate.value = true
        viewModelScope.launch {
            try {
                when (UpdateChecker.checkNow(backupOnly)) {
                    is UpdateResult.Available -> Unit
                    UpdateResult.UpToDate -> say("You have the latest version")
                    UpdateResult.NoRelease -> say("No release has been published yet")
                    UpdateResult.Failed -> say("Could not check for updates")
                }
            } finally {
                _checkingUpdate.value = false
            }
        }
    }

    fun exportLogs(uri: Uri) {
        viewModelScope.launch {
            val message = withContext(Dispatchers.IO) {
                try {
                    LogExport.write(app, uri)
                    "Logs exported"
                } catch (e: Exception) {
                    "Export failed: ${e.message ?: e.javaClass.simpleName}"
                }
            }
            say(message)
        }
    }

    fun refreshCache() {
        viewModelScope.launch { measureCache() }
    }

    private suspend fun measureCache() {
        _cacheBytes.value = withContext(Dispatchers.IO) { CacheStorage.usedBytes(cacheRoot) }
    }

    fun clearCache() {
        viewModelScope.launch {
            // Checked again here: a stream may have started since the dialog opened.
            if (!CacheStorage.canClear(TorrentEngine.status.value)) {
                say("The cache can't be cleared while a stream is running.")
                return@launch
            }
            val cleared = withContext(Dispatchers.IO) { CacheStorage.clear(cacheRoot) }
            measureCache()
            say(if (cleared) "Cache cleared" else "Some cache files could not be deleted")
        }
    }

    /** Empties the history and every resume position. The stash stays. */
    fun clearWatchHistory() {
        viewModelScope.launch {
            library.clearHistory()
            resume.clearAll()
            say("Watch history cleared")
        }
    }

    fun exportTo(uri: Uri) {
        viewModelScope.launch {
            val message = withContext(Dispatchers.IO) {
                try {
                    val lists = library.snapshot()
                    val document = BackupDocument(System.currentTimeMillis(), lists.stash, lists.history, resume.snapshot())
                    val bytes = BackupCodec.encode(document).toByteArray(Charsets.UTF_8)
                    val output = app.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("Could not open the file")
                    output.use { it.write(bytes) }
                    "Backup exported"
                } catch (e: Exception) {
                    "Export failed: ${e.message ?: e.javaClass.simpleName}"
                }
            }
            say(message)
        }
    }

    /** Reads and checks the file first; the stores are only touched once it is accepted. */
    fun importFrom(uri: Uri) {
        viewModelScope.launch {
            val message = withContext(Dispatchers.IO) {
                try {
                    val raw = readBackupText(uri)
                    when (val parsed = if (raw == null) null else BackupCodec.decode(raw)) {
                        null -> BackupFormat.MESSAGE_TOO_LARGE
                        is BackupParseResult.Rejected -> parsed.message
                        is BackupParseResult.Ok -> {
                            val merged = library.mergeBackup(parsed.document)
                            val positions = resume.mergeBackup(parsed.document.resume)
                            ImportCounts(merged.bookmarks, merged.titles, positions).summary
                        }
                    }
                } catch (e: Exception) {
                    "Import failed: ${e.message ?: e.javaClass.simpleName}"
                }
            }
            say(message)
        }
    }

    /** The file as text, or null when it is larger than [BackupFormat.MAX_IMPORT_BYTES]. */
    private fun readBackupText(uri: Uri): String? {
        val input = app.contentResolver.openInputStream(uri) ?: throw IOException("Could not open the file")
        return input.use { stream ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(8 * 1024)
            var total = 0
            while (true) {
                val n = stream.read(buffer)
                if (n < 0) break
                total += n
                if (total > BackupFormat.MAX_IMPORT_BYTES) return@use null
                out.write(buffer, 0, n)
            }
            // A byte order mark (some editors add one) is not part of the JSON.
            out.toString("UTF-8").removePrefix("\uFEFF")
        }
    }

    private fun say(message: String) {
        _messages.trySend(message)
    }
}
