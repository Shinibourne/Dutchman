package com.shinibourne.dutchman.presentation.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shinibourne.dutchman.data.extras.DetailExtrasRepository
import com.shinibourne.dutchman.data.model.MovieDto
import com.shinibourne.dutchman.data.repository.MovieRepository
import com.shinibourne.dutchman.data.repository.StreamRepository
import com.shinibourne.dutchman.presentation.state.DetailExtrasSections
import com.shinibourne.dutchman.presentation.state.LoadErrors
import com.shinibourne.dutchman.presentation.state.SourceItem
import com.shinibourne.dutchman.presentation.state.SourceProbeCoordinator
import com.shinibourne.dutchman.presentation.state.SourceRanker
import com.shinibourne.dutchman.presentation.state.UiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class MovieDetailViewModel @JvmOverloads constructor(
    savedStateHandle: SavedStateHandle,
    private val movieRepository: MovieRepository = MovieRepository(),
    private val streamRepository: StreamRepository = StreamRepository(),
    private val sourceRanker: SourceRanker = SourceRanker(),
    extrasRepository: DetailExtrasRepository = DetailExtrasRepository.shared
) : ViewModel() {

    val movieId: Int = savedStateHandle["movieId"]
        ?: throw IllegalArgumentException("Missing movieId in SavedStateHandle")

    private val _detailState = MutableStateFlow<UiState<MovieDto>>(UiState.Idle)
    val detailState: StateFlow<UiState<MovieDto>> = _detailState.asStateFlow()

    private val _streamState = MutableStateFlow<UiState<List<SourceItem>>>(UiState.Idle)
    val streamState: StateFlow<UiState<List<SourceItem>>> = _streamState.asStateFlow()

    val sourceProbe = SourceProbeCoordinator(viewModelScope)

    /** Saga, cast, trailer and similar films; loaded beside the details, never ahead of them. */
    val extras = DetailExtrasSections(
        scope = viewModelScope,
        fetch = { extrasRepository.movie(movieId) },
        loadSaga = { collectionId -> extrasRepository.saga(collectionId, movieId) }
    )

    init {
        loadMovieDetails()
        extras.start()
    }

    fun loadMovieDetails() {
        viewModelScope.launch {
            _detailState.value = UiState.Loading
            try {
                val movie = movieRepository.getMovieDetails(movieId)
                _detailState.value = UiState.Success(movie)
            } catch (e: Exception) {
                _detailState.value = UiState.Error(LoadErrors.message(e, "TMDB", "Failed to load movie details"))
            }
        }
    }

    /** The search in flight; a new one cancels it. */
    private var resolveJob: Job? = null

    fun resolveStream() {
        resolveJob?.cancel()
        resolveJob = viewModelScope.launch {
            _streamState.value = UiState.Loading
            try {
                val options = streamRepository.resolveMovieTorrents(movieId)
                // Ranking and codec probing run on Dispatchers.Default; the UI only gets the final rows.
                _streamState.value = UiState.Success(sourceRanker.rank(options))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _streamState.value = UiState.Error(e.localizedMessage ?: "Failed to find torrents")
            }
        }
    }
}
