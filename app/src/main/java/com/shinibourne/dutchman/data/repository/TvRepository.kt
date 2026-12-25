package com.shinibourne.dutchman.data.repository

import com.shinibourne.dutchman.data.api.NetworkClient
import com.shinibourne.dutchman.data.api.TmdbApi
import com.shinibourne.dutchman.data.model.TmdbEpisodeDto
import com.shinibourne.dutchman.data.model.TmdbPopularTvResponse
import com.shinibourne.dutchman.data.model.TvShowDto

class TvRepository(
    private val api: TmdbApi = NetworkClient.tmdbApi
) {
    suspend fun getPopularTvShows(page: Int = 1): TmdbPopularTvResponse {
        return api.getPopularTvShows(page)
    }

    suspend fun getTvList(path: String, page: Int = 1): TmdbPopularTvResponse =
        api.getTvList(path, page)

    suspend fun getSeasonEpisodes(tvId: Int, season: Int): List<TmdbEpisodeDto> =
        api.getTvSeason(tvId, season).episodes

    suspend fun getTvDetails(tvId: Int): TvShowDto {
        return api.getTvDetails(tvId)
    }

    suspend fun getEpisodeAirDate(tvId: Int, season: Int, episode: Int): String? =
        api.getTvSeason(tvId, season).episodes.firstOrNull { it.episodeNumber == episode }?.airDate
}
