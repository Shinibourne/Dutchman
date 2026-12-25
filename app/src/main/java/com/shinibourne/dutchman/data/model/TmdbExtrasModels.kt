package com.shinibourne.dutchman.data.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

/** `movie/{id}` or `tv/{id}` with `append_to_response=credits,videos,recommendations`; only the extras are read. */
@JsonClass(generateAdapter = true)
data class TmdbExtrasDto(
    @Json(name = "id") val id: Int,
    /** Movies only; null when the film is not part of a collection. */
    @Json(name = "belongs_to_collection") val belongsToCollection: TmdbCollectionRefDto? = null,
    @Json(name = "credits") val credits: TmdbCreditsDto? = null,
    @Json(name = "videos") val videos: TmdbVideosDto? = null,
    @Json(name = "recommendations") val recommendations: TmdbRelatedPageDto? = null
)

@JsonClass(generateAdapter = true)
data class TmdbCollectionRefDto(
    @Json(name = "id") val id: Int
)

@JsonClass(generateAdapter = true)
data class TmdbCreditsDto(
    @Json(name = "cast") val cast: List<TmdbCastDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class TmdbCastDto(
    @Json(name = "id") val id: Int = 0,
    @Json(name = "name") val name: String? = null,
    @Json(name = "character") val character: String? = null,
    @Json(name = "profile_path") val profilePath: String? = null,
    @Json(name = "order") val order: Int? = null
)

@JsonClass(generateAdapter = true)
data class TmdbVideosDto(
    @Json(name = "results") val results: List<TmdbVideoDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class TmdbVideoDto(
    @Json(name = "key") val key: String? = null,
    @Json(name = "name") val name: String? = null,
    @Json(name = "site") val site: String? = null,
    @Json(name = "type") val type: String? = null,
    @Json(name = "official") val official: Boolean? = null,
    /** ISO-8601, e.g. "2008-05-15T11:41:00.000Z"; compares correctly as text. */
    @Json(name = "published_at") val publishedAt: String? = null
)

/** `recommendations` (appended) and `{movie|tv}/{id}/similar` share this page shape. */
@JsonClass(generateAdapter = true)
data class TmdbRelatedPageDto(
    @Json(name = "results") val results: List<TmdbRelatedDto> = emptyList()
)

/** A movie has [title] and [releaseDate]; a show has [name] and [firstAirDate]. */
@JsonClass(generateAdapter = true)
data class TmdbRelatedDto(
    @Json(name = "id") val id: Int,
    @Json(name = "title") val title: String? = null,
    @Json(name = "name") val name: String? = null,
    @Json(name = "poster_path") val posterPath: String? = null,
    @Json(name = "vote_average") val voteAverage: Double? = null,
    @Json(name = "release_date") val releaseDate: String? = null,
    @Json(name = "first_air_date") val firstAirDate: String? = null
)

/** `collection/{id}`. */
@JsonClass(generateAdapter = true)
data class TmdbCollectionDto(
    @Json(name = "id") val id: Int,
    @Json(name = "parts") val parts: List<TmdbCollectionPartDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class TmdbCollectionPartDto(
    @Json(name = "id") val id: Int,
    @Json(name = "title") val title: String? = null,
    @Json(name = "poster_path") val posterPath: String? = null,
    @Json(name = "release_date") val releaseDate: String? = null
)
