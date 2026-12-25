package com.shinibourne.dutchman.data.browse

import com.shinibourne.dutchman.data.model.TmdbSearchResponse
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.QueryMap

data class GenreListDto(val genres: List<Genre> = emptyList())

interface BrowseApi {
    /** [media] is "movie" or "tv". Rows have no `media_type`. */
    @GET("discover/{media}")
    suspend fun discover(
        @Path("media") media: String,
        @QueryMap params: Map<String, String>
    ): TmdbSearchResponse

    @GET("genre/{media}/list")
    suspend fun genres(@Path("media") media: String): GenreListDto
}
