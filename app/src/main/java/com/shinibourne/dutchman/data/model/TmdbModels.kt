package com.shinibourne.dutchman.data.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class TmdbPopularMoviesResponse(
    @Json(name = "page") val page: Int,
    @Json(name = "results") val results: List<MovieDto>,
    @Json(name = "total_pages") val totalPages: Int,
    @Json(name = "total_results") val totalResults: Int
)

@JsonClass(generateAdapter = true)
data class TmdbPopularTvResponse(
    @Json(name = "page") val page: Int,
    @Json(name = "results") val results: List<TvShowDto>,
    @Json(name = "total_pages") val totalPages: Int,
    @Json(name = "total_results") val totalResults: Int
)

/** `search/multi`: movies, TV shows and people in one list; tell them apart by [TmdbSearchResultDto.mediaType]. */
@JsonClass(generateAdapter = true)
data class TmdbSearchResponse(
    @Json(name = "page") val page: Int = 1,
    @Json(name = "results") val results: List<TmdbSearchResultDto> = emptyList(),
    @Json(name = "total_pages") val totalPages: Int = 1,
    @Json(name = "total_results") val totalResults: Int = 0
)

/** One `search/multi` row. Every field but [id] is optional because people carry none of the title fields. */
@JsonClass(generateAdapter = true)
data class TmdbSearchResultDto(
    @Json(name = "id") val id: Int,
    /** "movie", "tv" or "person". */
    @Json(name = "media_type") val mediaType: String? = null,
    @Json(name = "title") val title: String? = null,
    @Json(name = "name") val name: String? = null,
    @Json(name = "poster_path") val posterPath: String? = null,
    @Json(name = "vote_average") val voteAverage: Double? = null,
    @Json(name = "release_date") val releaseDate: String? = null,
    @Json(name = "first_air_date") val firstAirDate: String? = null,
    @Json(name = "original_language") val originalLanguage: String? = null,
    @Json(name = "genre_ids") val genreIds: List<Int>? = null
)

@JsonClass(generateAdapter = true)
data class MovieDto(
    @Json(name = "id") val id: Int,
    @Json(name = "title") val title: String,
    @Json(name = "overview") val overview: String? = null,
    @Json(name = "poster_path") val posterPath: String? = null,
    @Json(name = "backdrop_path") val backdropPath: String? = null,
    @Json(name = "vote_average") val voteAverage: Double? = null,
    @Json(name = "release_date") val releaseDate: String? = null,
    /** Minutes. Only present on the details endpoint. */
    @Json(name = "runtime") val runtime: Int? = null,
    @Json(name = "original_title") val originalTitle: String? = null,
    @Json(name = "original_language") val originalLanguage: String? = null,
    /** ISO 3166-1 codes. */
    @Json(name = "origin_country") val originCountry: List<String>? = null,
    /** Only present on the details endpoint. */
    @Json(name = "genres") val genres: List<TmdbGenreDto>? = null
)

@JsonClass(generateAdapter = true)
data class TvShowDto(
    @Json(name = "id") val id: Int,
    @Json(name = "name") val name: String,
    @Json(name = "overview") val overview: String? = null,
    @Json(name = "poster_path") val posterPath: String? = null,
    @Json(name = "backdrop_path") val backdropPath: String? = null,
    @Json(name = "vote_average") val voteAverage: Double? = null,
    @Json(name = "first_air_date") val firstAirDate: String? = null,
    @Json(name = "original_name") val originalName: String? = null,
    @Json(name = "original_language") val originalLanguage: String? = null,
    @Json(name = "origin_country") val originCountry: List<String>? = null,
    /** Only present on the details endpoint. */
    @Json(name = "seasons") val seasons: List<TmdbSeasonSummaryDto>? = null,
    @Json(name = "genres") val genres: List<TmdbGenreDto>? = null
)

@JsonClass(generateAdapter = true)
data class TmdbGenreDto(
    @Json(name = "name") val name: String
)

@JsonClass(generateAdapter = true)
data class TmdbSeasonSummaryDto(
    @Json(name = "season_number") val seasonNumber: Int,
    @Json(name = "episode_count") val episodeCount: Int = 0
)

@JsonClass(generateAdapter = true)
data class ExternalIdsDto(
    @Json(name = "imdb_id") val imdbId: String? = null
)

@JsonClass(generateAdapter = true)
data class TmdbSeasonDto(
    @Json(name = "season_number") val seasonNumber: Int,
    @Json(name = "episodes") val episodes: List<TmdbEpisodeDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class TmdbEpisodeDto(
    @Json(name = "episode_number") val episodeNumber: Int,
    @Json(name = "name") val name: String? = null,
    @Json(name = "overview") val overview: String? = null,
    @Json(name = "still_path") val stillPath: String? = null,
    /** Minutes. */
    @Json(name = "runtime") val runtime: Int? = null,
    @Json(name = "air_date") val airDate: String? = null
)
