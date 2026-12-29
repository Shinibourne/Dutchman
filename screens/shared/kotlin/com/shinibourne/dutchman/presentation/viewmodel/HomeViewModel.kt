package com.shinibourne.dutchman.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.shinibourne.dutchman.data.repository.MovieRepository
import com.shinibourne.dutchman.data.repository.TvRepository
import com.shinibourne.dutchman.presentation.state.LoadErrors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The poster rows of the Movies and TV tabs. A null [path] is the "popular" endpoint. */
enum class HomeRow(val tv: Boolean, val label: String, val path: String?) {
    MOVIE_TRENDING(false, "Trending on the high seas", "trending/movie/week"),
    MOVIE_POPULAR(false, "Crew favourites", null),
    MOVIE_TOP_RATED(false, "Legendary treasure", "movie/top_rated"),
    MOVIE_NOW_PLAYING(false, "Fresh into port", "movie/now_playing"),
    TV_TRENDING(true, "Trending on the high seas", "trending/tv/week"),
    TV_POPULAR(true, "Crew favourites", null),
    TV_TOP_RATED(true, "Legendary treasure", "tv/top_rated"),
    TV_ON_THE_AIR(true, "Now sailing", "tv/on_the_air")
}

data class HomeTitle(
    val id: Int,
    val title: String,
    val posterPath: String?,
    val backdropPath: String?,
    val voteAverage: Double?
)

data class HomeRowState(
    val items: List<HomeTitle> = emptyList(),
    /** Last page loaded. */
    val page: Int = 0,
    val totalPages: Int = 1,
    val loading: Boolean = false,
    val error: String? = null
) {
    val hasMore: Boolean get() = page < totalPages
}

class HomeViewModel(
    private val movieRepository: MovieRepository = MovieRepository(),
    private val tvRepository: TvRepository = TvRepository()
) : ViewModel() {

    private val _rows = MutableStateFlow<Map<HomeRow, HomeRowState>>(emptyMap())
    val rows: StateFlow<Map<HomeRow, HomeRowState>> = _rows.asStateFlow()

    init {
        HomeRow.entries.forEach(::loadMore)
    }

    /** Loads the next page of [row]; does nothing while one is loading or after the last. Also the retry. */
    fun loadMore(row: HomeRow) {
        val before = _rows.value[row] ?: HomeRowState()
        if (before.loading || !before.hasMore) return
        _rows.update { it + (row to before.copy(loading = true, error = null)) }
        viewModelScope.launch {
            val after = try {
                val (items, totalPages) = fetch(row, before.page + 1)
                HomeRowState(
                    // TMDB pages can overlap, and list keys must be unique.
                    items = (before.items + items).distinctBy { it.id },
                    page = before.page + 1,
                    // TMDB serves no page past 500.
                    totalPages = minOf(totalPages, 500)
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                before.copy(error = LoadErrors.message(e, "TMDB", "Failed to load titles"))
            }
            _rows.update { it + (row to after) }
        }
    }

    private suspend fun fetch(row: HomeRow, page: Int): Pair<List<HomeTitle>, Int> =
        if (row.tv) {
            val response = row.path?.let { tvRepository.getTvList(it, page) }
                ?: tvRepository.getPopularTvShows(page)
            response.results.map {
                HomeTitle(it.id, it.name, it.posterPath, it.backdropPath, it.voteAverage)
            } to response.totalPages
        } else {
            val response = row.path?.let { movieRepository.getMovieList(it, page) }
                ?: movieRepository.getPopularMovies(page)
            response.results.map {
                HomeTitle(it.id, it.title, it.posterPath, it.backdropPath, it.voteAverage)
            } to response.totalPages
        }
}
