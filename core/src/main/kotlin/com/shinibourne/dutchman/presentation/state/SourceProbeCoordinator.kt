package com.shinibourne.dutchman.presentation.state

import com.shinibourne.dutchman.data.logs.AppLog
import com.shinibourne.dutchman.data.torrent.ProbeEngine
import com.shinibourne.dutchman.data.torrent.ProbeResult
import com.shinibourne.dutchman.data.torrent.SourceProbe
import com.shinibourne.dutchman.data.torrent.TorrentEngine
import com.shinibourne.dutchman.data.torrent.isStreaming
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class ProbeState(
    /** The list these results belong to. */
    val items: List<SourceItem> = emptyList(),
    val checking: Boolean = false,
    val results: List<ProbeResult> = emptyList(),
    /** Probing ran to its end, so the list may be re-ordered. False after a cancel. */
    val finished: Boolean = false
)

/** Runs one [SourceProbe] for the source list on screen. */
class SourceProbeCoordinator(
    private val scope: CoroutineScope,
    private val engine: () -> ProbeEngine = { TorrentEngine.probeEngine },
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val log: (String) -> Unit = { line -> AppLog.i(SourceProbe.TAG, line) }
) {
    private val _state = MutableStateFlow(ProbeState())
    val state: StateFlow<ProbeState> = _state.asStateFlow()
    private var job: Job? = null

    /** Does nothing during playback, or when [items] were already probed to the end. */
    fun start(items: List<SourceItem>, root: File) {
        val current = _state.value
        if (current.items == items && (current.finished || current.checking)) return
        cancel()
        val engine = engine()
        if (items.isEmpty() || engine.status.value.isStreaming) return
        _state.value = ProbeState(items, checking = true)
        job = scope.launch {
            val work = launch {
                SourceProbe(engine, root, dispatcher).probe(items.map { it.option }).collect { result ->
                    // A late result of a cancelled run must not touch the state.
                    ensureActive()
                    _state.update { it.copy(results = it.results + result) }
                }
            }
            val watcher = launch {
                engine.status.first { it.isStreaming }
                work.cancel()
            }
            work.join()
            watcher.cancel()
            if (work.isCancelled || engine.status.value.isStreaming) {
                _state.value = ProbeState()
            } else {
                _state.update { it.copy(checking = false, finished = true) }
                if (_state.value.results.isNotEmpty()) log(SourceItems.rerankedSummary(_state.value))
            }
        }
    }

    /** Play tapped, or the source list left the screen. Unfinished results are dropped; a finished order stays. */
    fun cancel() {
        job?.cancel()
        job = null
        _state.update { if (it.finished) it else ProbeState() }
    }
}
