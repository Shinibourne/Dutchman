package com.shinibourne.dutchman.data.asia

import com.squareup.moshi.Json
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.QueryMap

data class DiscoverItemDto(
    @Json(name = "id") val id: Int,
    /** Movies. */
    @Json(name = "title") val title: String? = null,
    @Json(name = "original_title") val originalTitle: String? = null,
    /** TV. */
    @Json(name = "name") val name: String? = null,
    @Json(name = "original_name") val originalName: String? = null,
    @Json(name = "poster_path") val posterPath: String? = null,
    @Json(name = "backdrop_path") val backdropPath: String? = null,
    @Json(name = "vote_average") val voteAverage: Double? = null
)

data class DiscoverResponseDto(
    @Json(name = "page") val page: Int = 1,
    @Json(name = "results") val results: List<DiscoverItemDto> = emptyList(),
    @Json(name = "total_pages") val totalPages: Int = 1
)

data class KeywordDto(
    @Json(name = "id") val id: Int,
    @Json(name = "name") val name: String
)

data class KeywordResponseDto(
    @Json(name = "results") val results: List<KeywordDto> = emptyList()
)

data class AlternativeTitleDto(
    @Json(name = "iso_3166_1") val country: String? = null,
    @Json(name = "title") val title: String? = null
)

/** Movies answer with `titles`, TV with `results`. */
data class AlternativeTitlesDto(
    @Json(name = "titles") val titles: List<AlternativeTitleDto>? = null,
    @Json(name = "results") val results: List<AlternativeTitleDto>? = null
) {
    val all: List<AlternativeTitleDto> get() = titles ?: results.orEmpty()
}

interface AsiaApi {
    /** [media] is "movie" or "tv". */
    @GET("discover/{media}")
    suspend fun discover(
        @Path("media") media: String,
        @QueryMap params: Map<String, String>
    ): DiscoverResponseDto

    @GET("search/keyword")
    suspend fun searchKeyword(@Query("query") query: String): KeywordResponseDto

    @GET("{media}/{id}/alternative_titles")
    suspend fun alternativeTitles(
        @Path("media") media: String,
        @Path("id") id: Int
    ): AlternativeTitlesDto
}
