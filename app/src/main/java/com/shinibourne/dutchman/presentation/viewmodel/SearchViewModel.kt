package com.shinibourne.dutchman.presentation.viewmodel

import com.shinibourne.dutchman.data.AppStores
import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.shinibourne.dutchman.data.browse.BrowseFilters
import com.shinibourne.dutchman.data.browse.BrowseRepository
import com.shinibourne.dutchman.data.browse.BrowseType
import com.shinibourne.dutchman.data.browse.TmdbGenres
import com.shinibourne.dutchman.data.search.RecentSearchStore
import com.shinibourne.dutchman.data.search.SearchFilter
import com.shinibourne.dutchman.data.search.SearchRepository
import com.shinibourne.dutchman.data.search.SearchRules
import com.shinibourne.dutchman.presentation.state.BrowseCoordinator
import com.shinibourne.dutchman.presentation.state.BrowseState
import com.shinibourne.dutchman.presentation.state.LoadErrors
import com.shinibourne.dutchman.presentation.state.SearchCoordinator
import com.shinibourne.dutchman.presentation.state.SearchPhase
import com.shinibourne.dutchman.presentation.state.SearchState
import com.shinibourne.dutchman.presentation.state.UiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SearchViewModel @JvmOverloads constructor(
    application: Application,
    savedStateHandle: SavedStateHandle,
    repository: SearchRepository = SearchRepository.live(),
    private val recents: RecentSearchStore = AppStores.recentSearches,
    private val browser: BrowseRepository = BrowseRepository.shared
) : AndroidViewModel(application) {

    private val coordinator = SearchCoordinator(
        scope = viewModelScope,
        search = { repository.search(it) },
        initialFilter = SearchFilter.fromRoute(savedStateHandle.get<String>("filter"))
    )

    val state: StateFlow<SearchState> = coordinator.state

    private val _filters = MutableStateFlow(BrowseFilters())
    val filters: StateFlow<BrowseFilters> = _filters.asStateFlow()

    private val _genres = MutableStateFlow<UiState<TmdbGenres>>(UiState.Idle)
    val genres: StateFlow<UiState<TmdbGenres>> = _genres.asStateFlow()

    private val browsing = BrowseCoordinator(viewModelScope) { request, page -> browser.load(request, page) }
    val browse: StateFlow<BrowseState> = browsing.state

    val recentSearches: StateFlow<List<String>> =
        recents.recents.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        loadGenres()
    }

    fun onQueryChange(raw: String) {
        coordinator.onQueryChange(raw)
        updateBrowse()
    }

    fun clearQuery() = onQueryChange("")

    /** A chip was tapped; it takes over from a type set in the sheet. */
    fun setFilter(filter: SearchFilter) {
        coordinator.setFilter(filter)
        val current = _filters.value
        _filters.value = prune(
            if (current.type != null) current.copy(type = BrowseType.fromChip(filter)) else current
        )
        updateBrowse()
    }

    /** "Show results" in the sheet, or a removed filter chip. */
    fun applyFilters(filters: BrowseFilters) {
        coordinator.setFilter(filters.type?.chip() ?: SearchFilter.ALL)
        _filters.value = prune(filters)
        updateBrowse()
    }

    /** A genre of the "Browse by genre" row: movies and TV of that genre. */
    fun browseGenre(name: String) = applyFilters(BrowseFilters(genres = setOf(name)))

    fun loadMoreBrowse() = browsing.loadMore()

    /** Also the retry; does nothing once the lists are loaded or while they are loading. */
    fun loadGenres() {
        if (_genres.value is UiState.Success || _genres.value is UiState.Loading) return
        _genres.value = UiState.Loading
        viewModelScope.launch {
            _genres.value = try {
                UiState.Success(browser.genres.load())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UiState.Error(LoadErrors.message(e, "TMDB", "Failed to load genres"))
            }
        }
    }

    /** Drops genres that the type being looked at does not offer. */
    private fun prune(filters: BrowseFilters): BrowseFilters {
        if (filters.genres.isEmpty()) return filters
        val type = filters.effective(state.value.filter).type
        val offered = if (type == BrowseType.ANIME) TmdbGenres.ANIME_GENRES
        else browser.genres.cached?.names(type) ?: return filters
        return filters.copy(genres = filters.genres.filter { it in offered }.toSet())
    }

    /** Browsing is for an empty field with filters set. */
    private fun updateBrowse() {
        val filters = _filters.value
        val wanted = state.value.query.isBlank() && filters.isActive
        browsing.show(if (wanted) filters.effective(state.value.filter) else null)
    }

    /** Keyboard "search": runs now and files the query under recent searches. */
    fun submit() {
        coordinator.submit()
        record(state.value.query)
    }

    fun retry() = coordinator.submit()

    fun searchRecent(query: String) {
        coordinator.searchNow(query)
        updateBrowse()
    }

    /** A result was opened: the query that found it is worth keeping. */
    fun onResultOpened() {
        val phase = state.value.phase
        record(if (phase is SearchPhase.Done) phase.query else state.value.query)
    }

    fun removeRecent(query: String) {
        viewModelScope.launch { recents.remove(query) }
    }

    fun clearRecents() {
        viewModelScope.launch { recents.clear() }
    }

    private fun record(query: String) {
        if (SearchRules.isSearchable(query)) viewModelScope.launch { recents.add(query) }
    }
}
