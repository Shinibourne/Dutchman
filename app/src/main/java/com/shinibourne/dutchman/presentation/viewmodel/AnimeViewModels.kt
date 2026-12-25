package com.shinibourne.dutchman.presentation.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shinibourne.dutchman.data.anime.AniListClient
import com.shinibourne.dutchman.data.anime.AnimeExtras
import com.shinibourne.dutchman.data.anime.AnimeHome
import com.shinibourne.dutchman.data.anime.AnimeMappingStore
import com.shinibourne.dutchman.data.anime.AnimeRelated
import com.shinibourne.dutchman.data.anime.AnimeMedia
import com.shinibourne.dutchman.data.anime.AnimeQuery
import com.shinibourne.dutchman.data.anime.AnimeRowKind
import com.shinibourne.dutchman.data.anime.AnimeSourceRegistry
import com.shinibourne.dutchman.presentation.state.LoadErrors
import com.shinibourne.dutchman.presentation.state.Section
import com.shinibourne.dutchman.presentation.state.SourceItem
import com.shinibourne.dutchman.presentation.state.SourceProbeCoordinator
import com.shinibourne.dutchman.presentation.state.SourceRanker
import com.shinibourne.dutchman.presentation.state.UiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Runs [block] into [state], leaving cancellation alone. */
private suspend fun <T> load(
    state: MutableStateFlow<UiState<T>>,
    fallback: String,
    errorMessage: (Exception) -> String = { it.localizedMessage ?: fallback },
    block: suspend () -> T
) {
    state.value = UiState.Loading
    state.value = try {
        UiState.Success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        UiState.Error(errorMessage(e))
    }
}

data class AnimeRowState(
    val items: List<AnimeMedia> = emptyList(),
    /** Last page loaded. */
    val page: Int = 1,
    val hasMore: Boolean = true,
    val loading: Boolean = false,
    val error: String? = null
)

class AnimeHomeViewModel : ViewModel() {
    private val client = AniListClient.shared

    private val _rows = MutableStateFlow<Map<AnimeRowKind, AnimeRowState>>(emptyMap())
    val rows: StateFlow<Map<AnimeRowKind, AnimeRowState>> = _rows.asStateFlow()
    private val rowJobs = mutableMapOf<AnimeRowKind, Job>()

    private val _home = MutableStateFlow<UiState<AnimeHome>>(UiState.Idle)
    val home: StateFlow<UiState<AnimeHome>> = _home.asStateFlow()

    init {
        loadHome()
    }

    fun loadHome() {
        rowJobs.values.forEach { it.cancel() }
        viewModelScope.launch {
            load(_home, "Failed to load anime") {
                client.home().also { home ->
                    _rows.value = AnimeRowKind.entries.associateWith { row ->
                        val items = row.of(home)
                        AnimeRowState(items, hasMore = items.size >= AniListClient.ROW_PAGE_SIZE)
                    }
                }
            }
        }
    }

    /** Loads the next page of [row]; does nothing while one is loading or after the last. Also the retry. */
    fun loadMore(row: AnimeRowKind) {
        val before = _rows.value[row] ?: return
        if (before.loading || !before.hasMore) return
        _rows.update { it + (row to before.copy(loading = true, error = null)) }
        rowJobs[row] = viewModelScope.launch {
            val after = try {
                val next = client.rowPage(row, before.page + 1)
                AnimeRowState(
                    // Rankings shift between requests, and list keys must be unique.
                    items = (before.items + next.items).distinctBy { it.id },
                    page = before.page + 1,
                    hasMore = next.hasNext
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                before.copy(error = e.localizedMessage ?: "Failed to load anime")
            }
            _rows.update { it + (row to after) }
        }
    }
}

class AnimeDetailViewModel @JvmOverloads constructor(
    application: Application,
    savedStateHandle: SavedStateHandle,
    private val client: AniListClient = AniListClient.shared,
    private val mapping: AnimeMappingStore = AnimeMappingStore.get(application.filesDir),
    private val sources: AnimeSourceRegistry = AnimeSourceRegistry(),
    private val sourceRanker: SourceRanker = SourceRanker()
) : AndroidViewModel(application) {

    val anilistId: Int = savedStateHandle["anilistId"]
        ?: throw IllegalArgumentException("Missing anilistId in SavedStateHandle")

    private val _detail = MutableStateFlow<UiState<AnimeMedia>>(UiState.Idle)
    val detail: StateFlow<UiState<AnimeMedia>> = _detail.asStateFlow()

    private val _streams = MutableStateFlow<UiState<List<SourceItem>>>(UiState.Idle)
    val streams: StateFlow<UiState<List<SourceItem>>> = _streams.asStateFlow()

    private val _selectedEpisode = MutableStateFlow<Int?>(null)
    val selectedEpisode: StateFlow<Int?> = _selectedEpisode.asStateFlow()

    /** Episode the listed sources were resolved for; null for a movie. */
    var resolvedEpisode: Int? = null
        private set

    private var streamJob: Job? = null

    val sourceProbe = SourceProbeCoordinator(viewModelScope)

    private val _related = MutableStateFlow<Section<List<AnimeRelated>>>(Section.Loading)
    val related: StateFlow<Section<List<AnimeRelated>>> = _related.asStateFlow()

    private val _similar = MutableStateFlow<Section<List<AnimeRelated>>>(Section.Loading)
    val similar: StateFlow<Section<List<AnimeRelated>>> = _similar.asStateFlow()

    init {
        loadDetail()
        loadExtras()
    }

    /** Related seasons and recommendations, on their own query beside the details; errors hide the rows quietly. */
    private fun loadExtras() {
        viewModelScope.launch {
            val extras: AnimeExtras? = try {
                client.extras(anilistId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
            _related.value = extras?.related.orEmpty().let { if (it.isEmpty()) Section.Hidden else Section.Ready(it) }
            _similar.value = extras?.recommendations.orEmpty().let { if (it.isEmpty()) Section.Hidden else Section.Ready(it) }
        }
    }

    fun loadDetail() {
        viewModelScope.launch {
            val fallback = "Failed to load anime details"
            load(_detail, fallback, { LoadErrors.message(it, "AniList", fallback) }) { client.detail(anilistId) }
        }
    }

    fun resolve(episode: Int?) {
        val media = (_detail.value as? UiState.Success)?.data ?: return
        streamJob?.cancel()
        _selectedEpisode.value = episode
        streamJob = viewModelScope.launch {
            load(_streams, "Failed to find torrents") {
                val ids = mapping.idsFor(media.id)
                val items = sourceRanker.rank(sources.search(AnimeQuery(media, episode, ids)))
                resolvedEpisode = episode
                items
            }
        }
    }
}
