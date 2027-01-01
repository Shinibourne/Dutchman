package com.shinibourne.dutchman.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shinibourne.dutchman.AppConfig
import com.shinibourne.dutchman.data.backup.Backup
import com.shinibourne.dutchman.data.logs.AppLog
import com.shinibourne.dutchman.data.transfer.Received
import com.shinibourne.dutchman.data.transfer.Transfer
import com.shinibourne.dutchman.data.transfer.TransferException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

sealed interface TransferState {
    data object Closed : TransferState

    /** Waiting for the other device. [note]: why this is a new code. */
    data class Showing(val code: String, val note: String? = null) : TransferState

    data object Expired : TransferState

    /** [busy]: looking for the other device. */
    data class Entering(val error: String? = null, val busy: Boolean = false) : TransferState
    data class Done(val device: String, val summary: String) : TransferState
    data class Failed(val message: String) : TransferState
}

/** "Transfer": stash and history to and from another device on the same network. */
class TransferViewModel : ViewModel() {
    private val _state = MutableStateFlow<TransferState>(TransferState.Closed)
    val state: StateFlow<TransferState> = _state.asStateFlow()
    private var job: Job? = null

    fun showCode() = run {
        var note: String? = null
        while (true) {
            val code = Transfer.newCode()
            _state.value = TransferState.Showing(code, note)
            var tooManyTries = false
            val received = withTimeoutOrNull(CODE_LASTS_MS) {
                Transfer.host(code, AppConfig.deviceName, Backup.snapshot()).also { tooManyTries = it == null }
            }
            when {
                received != null -> return@run finish(received)
                tooManyTries -> note = "Too many wrong codes, so here is a new one."
                else -> {
                    _state.value = TransferState.Expired
                    return@run
                }
            }
        }
    }

    fun enterCode() {
        job?.cancel()
        _state.value = TransferState.Entering()
    }

    fun join(code: String) = run {
        _state.value = TransferState.Entering(busy = true)
        try {
            finish(Transfer.join(code, AppConfig.deviceName, Backup.snapshot()))
        } catch (e: TransferException) {
            _state.value = TransferState.Entering(error = e.message)
        }
    }

    fun close() {
        job?.cancel()
        _state.value = TransferState.Closed
    }

    private suspend fun finish(received: Received) {
        val counts = Backup.merge(received.document)
        AppLog.i("Transfer", "Done: $counts")
        _state.value = TransferState.Done(received.device, counts.transferred)
    }

    private fun run(work: suspend () -> Unit) {
        job?.cancel()
        job = viewModelScope.launch {
            try {
                work()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.e("Transfer", "Failed", e)
                _state.value = TransferState.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private companion object {
        const val CODE_LASTS_MS = 5 * 60_000L
    }
}
