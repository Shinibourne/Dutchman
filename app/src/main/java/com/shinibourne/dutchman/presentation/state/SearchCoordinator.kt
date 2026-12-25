package com.shinibourne.dutchman.presentation.state

import com.shinibourne.dutchman.data.search.SearchFilter
import com.shinibourne.dutchman.data.search.SearchResults
import com.shinibourne.dutchman.data.search.SearchRules
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface SearchPhase {
    /** Nothing to search for: the query is empty or shorter than [SearchRules.MIN_LENGTH]. */
    data object Idle : SearchPhase

    data object Loading : SearchPhase

    /** [query] is the normalized text [results] answer, which may differ from what the field holds now. */
    data class Done(val query: String, val results: SearchResults) : SearchPhase

    data class Failed(val message: String) : SearchPhase
}

data class SearchState(
    val query: String = "",
    val filter: SearchFilter = SearchFilter.ALL,
    val phase: SearchPhase = SearchPhase.Idle
)

/**
 * Turns typing into searches: waits [debounceMs] after the last change, skips queries under
 * [SearchRules.MIN_LENGTH], and cancels the request in flight whenever the query changes.
 */
class SearchCoordinator(
    private val scope: CoroutineScope,
    private val search: suspend (String) -> SearchResults,
    initialFilter: SearchFilter = SearchFilter.ALL,
    private val debounceMs: Long = SearchRules.DEBOUNCE_MS
) {
    private val _state = MutableStateFlow(SearchState(filter = initialFilter))
    val state: StateFlow<SearchState> = _state.asStateFlow()

    private var job: Job? = null

    /** The field changed: search after the typing pause. */
    fun onQueryChange(raw: String) {
        _state.update { it.copy(query = raw) }
        schedule(raw, debounceMs)
    }

    /** Sets the field and searches at once: a tapped recent search. */
    fun searchNow(raw: String) {
        _state.update { it.copy(query = raw) }
        schedule(raw, 0L)
    }

    /** Keyboard "search" and Retry: search the field's text without waiting. */
    fun submit() = schedule(_state.value.query, 0L)

    fun setFilter(filter: SearchFilter) {
        _state.update { it.copy(filter = filter) }
    }

    private fun schedule(raw: String, waitMs: Long) {
        job?.cancel()
        val query = SearchRules.normalize(raw)
        if (!SearchRules.isSearchable(raw)) {
            job = null
            _state.update { it.copy(phase = SearchPhase.Idle) }
            return
        }
        job = scope.launch {
            if (waitMs > 0) delay(waitMs)
            _state.update { it.copy(phase = SearchPhase.Loading) }
            val phase = try {
                SearchPhase.Done(query, search(query))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SearchPhase.Failed(LoadErrors.message(e, "the archive", "Search failed"))
            }
            _state.update { it.copy(phase = phase) }
        }
    }
}
