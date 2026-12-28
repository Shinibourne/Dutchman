package com.shinibourne.dutchman.presentation.state

import com.shinibourne.dutchman.data.browse.BrowseFilters
import com.shinibourne.dutchman.data.browse.BrowsePage
import com.shinibourne.dutchman.data.search.SearchHit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BrowseState(
    /** What [items] answer; null while nothing is being browsed. */
    val request: BrowseFilters? = null,
    val items: List<SearchHit> = emptyList(),
    /** Last page loaded. */
    val page: Int = 0,
    val hasMore: Boolean = false,
    val loading: Boolean = false,
    val error: String? = null
)

/** Pages through one browse request at a time. */
class BrowseCoordinator(
    private val scope: CoroutineScope,
    private val load: suspend (BrowseFilters, Int) -> BrowsePage
) {
    private val _state = MutableStateFlow(BrowseState())
    val state: StateFlow<BrowseState> = _state.asStateFlow()

    private var job: Job? = null

    /** Starts [request] from page 1 unless it is already showing; null stops browsing. */
    fun show(request: BrowseFilters?) {
        if (request == _state.value.request) return
        job?.cancel()
        _state.value = BrowseState(request, hasMore = request != null)
        loadMore()
    }

    /** Loads the next page; does nothing while one is loading or after the last. Also the retry. */
    fun loadMore() {
        val before = _state.value
        val request = before.request ?: return
        if (before.loading || !before.hasMore) return
        _state.update { it.copy(loading = true, error = null) }
        job = scope.launch {
            try {
                var page = before.page
                var items = before.items
                var hasMore = true
                var tries = 0
                // A page can come back empty after filtering; an empty grid would never ask for the next.
                while (hasMore && items.size == before.items.size && tries++ < MAX_EMPTY_PAGES) {
                    val next = load(request, ++page)
                    // Pages can overlap, and list keys must be unique.
                    items = (items + next.hits).distinctBy { it.kind to it.id }
                    hasMore = next.hasMore
                }
                _state.update { it.copy(items = items, page = page, hasMore = hasMore, loading = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val message = LoadErrors.message(e, "the archive", "Failed to load titles")
                _state.update { it.copy(loading = false, error = message) }
            }
        }
    }

    private companion object {
        const val MAX_EMPTY_PAGES = 3
    }
}
