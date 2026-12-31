package com.shinibourne.dutchman.presentation.viewmodel

import com.shinibourne.dutchman.AppConfig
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
import com.shinibourne.dutchman.data.anime.FillerStore
import com.shinibourne.dutchman.data.AppStores
import com.shinibourne.dutchman.data.settings.SettingsStore
import com.shinibourne.dutchman.presentation.state.LoadErrors
import com.shinibourne.dutchman.presentation.state.Section
import com.shinibourne.dutchman.presentation.state.SourceItem
import com.shinibourne.dutchman.presentation.state.SourceProbeCoordinator
import com.shinibourne.dutchman.presentation.state.SourceRanker
import com.shinibourne.dutchman.presentation.state.UiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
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

class AnimeHomeViewModel(private val client: AniListClient = AniListClient.shared) : ViewModel() {

    private val _rows = MutableStateFlow<Map<AnimeRowKind, AnimeRowState>>(emptyMap())
    val rows: StateFlow<Map<AnimeRowKind, AnimeRowState>> = _rows.asStateFlow()
    private val rowJobs = mutableMapOf<AnimeRowKind, Job>()

    private val _home = MutableStateFlow<UiState<AnimeHome>>(UiState.Idle)
    val home: StateFlow<UiState<AnimeHome>> = _home.asStateFlow()

    init {
        loadHome()
    }

    /** Shows the page of last time, if there is one, until the new one is here. It stays when that fails. */
    fun loadHome() {
        rowJobs.values.forEach { it.cancel() }
        viewModelScope.launch {
            _home.value = UiState.Loading
            val saved = client.savedHome()
            if (saved != null) show(saved)
            try {
                show(client.home())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (saved == null) _home.value = UiState.Error(e.localizedMessage ?: "Failed to load anime")
            }
        }
    }

    private fun show(home: AnimeHome) {
        _rows.update { before ->
            AnimeRowKind.entries.associateWith { row ->
                val items = row.of(home)
                // A row that has been scrolled past its first page meanwhile stays as it is.
                before[row]?.takeIf { it.page > 1 || it.loading }
                    ?: AnimeRowState(items, hasMore = items.size >= AniListClient.ROW_PAGE_SIZE)
            }
        }
        _home.value = UiState.Success(home)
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
    savedStateHandle: SavedStateHandle,
    private val client: AniListClient = AniListClient.shared,
    private val mapping: AnimeMappingStore = AnimeMappingStore.get(AppConfig.filesDir),
    private val sources: AnimeSourceRegistry = AnimeSourceRegistry(),
    private val fillerStore: FillerStore = FillerStore.shared,
    private val settings: SettingsStore = AppStores.settings,
    private val sourceRanker: SourceRanker = SourceRanker()
) : ViewModel() {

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

    /** Empty until it is known, and for an anime without any. */
    private val _filler = MutableStateFlow<Set<Int>>(emptySet())
    val filler: StateFlow<Set<Int>> = _filler.asStateFlow()

    val hideFiller: StateFlow<Boolean> = settings.hideFiller.stateIn(viewModelScope, SharingStarted.Eagerly, false)

    /** The episodes that are neither listed nor played next. */
    val skipped: Set<Int> get() = if (hideFiller.value) filler.value else emptySet()

    fun setHideFiller(on: Boolean) {
        viewModelScope.launch { settings.setHideFiller(on) }
    }

    private fun loadFiller(anime: AnimeMedia) {
        // Short seasons have none, and Tenrai is free: it isn't asked without need.
        val malId = anime.malId?.takeIf { !anime.isMovie && anime.episodeCount > MIN_EPISODES } ?: return
        viewModelScope.launch { _filler.value = fillerStore.of(malId, airing = anime.nextAiringEpisode != null) }
    }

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
            (_detail.value as? UiState.Success)?.let { loadFiller(it.data) }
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

    private companion object {
        const val MIN_EPISODES = 14
    }
}
