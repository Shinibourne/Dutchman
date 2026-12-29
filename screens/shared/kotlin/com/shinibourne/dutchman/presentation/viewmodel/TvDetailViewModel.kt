package com.shinibourne.dutchman.presentation.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shinibourne.dutchman.data.extras.DetailExtrasRepository
import com.shinibourne.dutchman.data.model.TmdbEpisodeDto
import com.shinibourne.dutchman.data.model.TvShowDto
import com.shinibourne.dutchman.data.repository.StreamRepository
import com.shinibourne.dutchman.data.repository.TvRepository
import com.shinibourne.dutchman.presentation.state.DetailExtrasSections
import com.shinibourne.dutchman.presentation.state.LoadErrors
import com.shinibourne.dutchman.presentation.state.SourceItem
import com.shinibourne.dutchman.presentation.state.SourceProbeCoordinator
import com.shinibourne.dutchman.presentation.state.SourceRanker
import com.shinibourne.dutchman.presentation.state.UiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class TvDetailViewModel @JvmOverloads constructor(
    savedStateHandle: SavedStateHandle,
    private val tvRepository: TvRepository = TvRepository(),
    private val streamRepository: StreamRepository = StreamRepository(),
    private val sourceRanker: SourceRanker = SourceRanker(),
    extrasRepository: DetailExtrasRepository = DetailExtrasRepository.shared
) : ViewModel() {

    val tvId: Int = savedStateHandle["tvId"]
        ?: throw IllegalArgumentException("Missing tvId in SavedStateHandle")

    private val _selectedSeason = MutableStateFlow(savedStateHandle.get<Int>("season") ?: 1)
    val selectedSeason: StateFlow<Int> = _selectedSeason.asStateFlow()

    private val _selectedEpisode = MutableStateFlow(savedStateHandle.get<Int>("episode") ?: 1)
    val selectedEpisode: StateFlow<Int> = _selectedEpisode.asStateFlow()

    private val _detailState = MutableStateFlow<UiState<TvShowDto>>(UiState.Idle)
    val detailState: StateFlow<UiState<TvShowDto>> = _detailState.asStateFlow()

    private val _streamState = MutableStateFlow<UiState<List<SourceItem>>>(UiState.Idle)
    val streamState: StateFlow<UiState<List<SourceItem>>> = _streamState.asStateFlow()

    val sourceProbe = SourceProbeCoordinator(viewModelScope)

    /** Episode lists by season number, for the episode list on the details screen. */
    private val _episodes = MutableStateFlow<Map<Int, UiState<List<TmdbEpisodeDto>>>>(emptyMap())
    val episodes: StateFlow<Map<Int, UiState<List<TmdbEpisodeDto>>>> = _episodes.asStateFlow()

    /** Cast, trailer and similar shows; loaded beside the details, never ahead of them. */
    val extras = DetailExtrasSections(viewModelScope, fetch = { extrasRepository.tv(tvId) })

    init {
        loadTvDetails()
        extras.start()
    }

    fun loadTvDetails() {
        viewModelScope.launch {
            _detailState.value = UiState.Loading
            try {
                val tvShow = tvRepository.getTvDetails(tvId)
                _detailState.value = UiState.Success(tvShow)
            } catch (e: Exception) {
                _detailState.value = UiState.Error(LoadErrors.message(e, "TMDB", "Failed to load TV show details"))
            }
        }
    }

    /** Does nothing when [season] is loaded or loading; also the retry. */
    fun loadEpisodes(season: Int) {
        val current = _episodes.value[season]
        if (current is UiState.Loading || current is UiState.Success) return
        _episodes.update { it + (season to UiState.Loading) }
        viewModelScope.launch {
            val result = try {
                UiState.Success(tvRepository.getSeasonEpisodes(tvId, season))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UiState.Error(LoadErrors.message(e, "TMDB", "Failed to load episodes"))
            }
            _episodes.update { it + (season to result) }
        }
    }

    fun setSeason(season: Int) {
        _selectedSeason.value = season
    }

    fun setEpisode(episode: Int) {
        _selectedEpisode.value = episode
    }

    /** Season and episode the current source list was resolved for (the dropdowns can move on afterwards). */
    var resolvedSeasonEpisode: Pair<Int, Int>? = null
        private set

    /** TMDB air date of the resolved episode; only looked up when no sources were found. */
    var resolvedAirDate: String? = null
        private set

    /** The search in flight; a new one cancels it, so an older episode's sources never replace a newer one's. */
    private var resolveJob: Job? = null

    fun resolveStream() {
        resolveJob?.cancel()
        resolveJob = viewModelScope.launch {
            _streamState.value = UiState.Loading
            val season = _selectedSeason.value
            val episode = _selectedEpisode.value
            try {
                val options = streamRepository.resolveTvTorrents(
                    tmdbId = tvId,
                    season = season,
                    episode = episode
                )
                // Ranking and codec probing run on Dispatchers.Default; the UI only gets the final rows.
                val items = sourceRanker.rank(options)
                resolvedSeasonEpisode = season to episode
                resolvedAirDate = if (items.isEmpty()) airDate(season, episode) else null
                _streamState.value = UiState.Success(items)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _streamState.value = UiState.Error(e.localizedMessage ?: "Failed to find torrents")
            }
        }
    }

    private suspend fun airDate(season: Int, episode: Int): String? = try {
        tvRepository.getEpisodeAirDate(tvId, season, episode)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }
}
