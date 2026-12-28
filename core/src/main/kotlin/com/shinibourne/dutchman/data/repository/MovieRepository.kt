package com.shinibourne.dutchman.data.repository

import com.shinibourne.dutchman.data.api.NetworkClient
import com.shinibourne.dutchman.data.api.TmdbApi
import com.shinibourne.dutchman.data.model.MovieDto
import com.shinibourne.dutchman.data.model.TmdbPopularMoviesResponse
import com.shinibourne.dutchman.data.model.TmdbSearchResponse

class MovieRepository(
    private val api: TmdbApi = NetworkClient.tmdbApi
) {
    suspend fun getPopularMovies(page: Int = 1): TmdbPopularMoviesResponse {
        return api.getPopularMovies(page)
    }

    suspend fun getMovieList(path: String, page: Int = 1): TmdbPopularMoviesResponse =
        api.getMovieList(path, page)

    /** TMDB `search/multi` without adult titles; the response still holds people. See [com.shinibourne.dutchman.data.search.SearchMapper]. */
    suspend fun searchMulti(query: String, page: Int = 1): TmdbSearchResponse =
        api.searchMulti(query = query, page = page, includeAdult = false)

    suspend fun getMovieDetails(movieId: Int): MovieDto {
        return api.getMovieDetails(movieId)
    }
}
