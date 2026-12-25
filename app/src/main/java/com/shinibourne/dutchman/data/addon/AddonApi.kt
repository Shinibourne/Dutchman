package com.shinibourne.dutchman.data.addon

import retrofit2.http.GET
import retrofit2.http.Url

interface AddonApi {

    /** [url] is the full addon stream URL, e.g. {base}/stream/movie/tt0137523.json */
    @GET
    suspend fun getStreams(@Url url: String): AddonStreamResponse
}

object AddonUrls {
    fun movie(base: String, imdbId: String) =
        "${base.trimEnd('/')}/stream/movie/$imdbId.json"

    fun episode(base: String, imdbId: String, season: Int, episode: Int) =
        "${base.trimEnd('/')}/stream/series/$imdbId:$season:$episode.json"

    fun kitsuMovie(base: String, kitsuId: String) =
        "${base.trimEnd('/')}/stream/movie/kitsu:$kitsuId.json"

    fun kitsuEpisode(base: String, kitsuId: String, episode: Int) =
        "${base.trimEnd('/')}/stream/series/kitsu:$kitsuId:$episode.json"
}
