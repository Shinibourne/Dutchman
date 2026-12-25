package com.shinibourne.dutchman.data.api

import com.shinibourne.dutchman.data.model.ExternalIdsDto
import com.shinibourne.dutchman.data.model.TmdbCollectionDto
import com.shinibourne.dutchman.data.model.TmdbExtrasDto
import com.shinibourne.dutchman.data.model.TmdbRelatedPageDto
import com.shinibourne.dutchman.data.model.MovieDto
import com.shinibourne.dutchman.data.model.TmdbPopularMoviesResponse
import com.shinibourne.dutchman.data.model.TmdbPopularTvResponse
import com.shinibourne.dutchman.data.model.TmdbSearchResponse
import com.shinibourne.dutchman.data.model.TmdbSeasonDto
import com.shinibourne.dutchman.data.model.TvShowDto
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

interface TmdbApi {

    @GET("movie/popular")
    suspend fun getPopularMovies(
        @Query("page") page: Int = 1
    ): TmdbPopularMoviesResponse

    @GET("tv/popular")
    suspend fun getPopularTvShows(
        @Query("page") page: Int = 1
    ): TmdbPopularTvResponse

    /** [path] is a list endpoint such as "movie/top_rated" or "trending/movie/week". */
    @GET("{path}")
    suspend fun getMovieList(
        @Path("path", encoded = true) path: String,
        @Query("page") page: Int = 1
    ): TmdbPopularMoviesResponse

    /** [path] is a list endpoint such as "tv/on_the_air" or "trending/tv/week". */
    @GET("{path}")
    suspend fun getTvList(
        @Path("path", encoded = true) path: String,
        @Query("page") page: Int = 1
    ): TmdbPopularTvResponse

    /** Movies, TV shows and people matching [query]; callers keep the first two. */
    @GET("search/multi")
    suspend fun searchMulti(
        @Query("query") query: String,
        @Query("page") page: Int = 1,
        @Query("include_adult") includeAdult: Boolean = false
    ): TmdbSearchResponse

    @GET("movie/{movieId}")
    suspend fun getMovieDetails(
        @Path("movieId") movieId: Int
    ): MovieDto

    @GET("tv/{tvId}")
    suspend fun getTvDetails(
        @Path("tvId") tvId: Int
    ): TvShowDto

    @GET("movie/{movieId}/external_ids")
    suspend fun getMovieExternalIds(
        @Path("movieId") movieId: Int
    ): ExternalIdsDto

    @GET("tv/{tvId}/external_ids")
    suspend fun getTvExternalIds(
        @Path("tvId") tvId: Int
    ): ExternalIdsDto

    @GET("tv/{tvId}/season/{season}")
    suspend fun getTvSeason(
        @Path("tvId") tvId: Int,
        @Path("season") season: Int
    ): TmdbSeasonDto
}

/**
 * The detail pages' extras (cast, trailer, recommendations, saga). A separate interface so [TmdbApi] and its
 * implementations stay as they are.
 */
interface TmdbExtrasApi {

    @GET("movie/{movieId}")
    suspend fun getMovieExtras(
        @Path("movieId") movieId: Int,
        @Query("append_to_response") append: String = APPEND_EXTRAS
    ): TmdbExtrasDto

    @GET("tv/{tvId}")
    suspend fun getTvExtras(
        @Path("tvId") tvId: Int,
        @Query("append_to_response") append: String = APPEND_EXTRAS
    ): TmdbExtrasDto

    @GET("collection/{collectionId}")
    suspend fun getCollection(@Path("collectionId") collectionId: Int): TmdbCollectionDto

    @GET("movie/{movieId}/similar")
    suspend fun getMovieSimilar(@Path("movieId") movieId: Int): TmdbRelatedPageDto

    @GET("tv/{tvId}/similar")
    suspend fun getTvSimilar(@Path("tvId") tvId: Int): TmdbRelatedPageDto

    companion object {
        const val APPEND_EXTRAS = "credits,videos,recommendations"
    }
}
