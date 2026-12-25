package com.shinibourne.dutchman.scraper

import com.shinibourne.dutchman.data.addon.AddonApi
import com.shinibourne.dutchman.data.addon.AddonRegistry
import com.shinibourne.dutchman.data.addon.AddonStreamResponse
import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.addon.TorrentParser
import com.shinibourne.dutchman.data.api.TmdbApi
import com.shinibourne.dutchman.data.device.DeviceCodecCaps
import com.shinibourne.dutchman.data.model.ExternalIdsDto
import com.shinibourne.dutchman.data.model.MovieDto
import com.shinibourne.dutchman.data.model.TmdbPopularMoviesResponse
import com.shinibourne.dutchman.data.model.TmdbPopularTvResponse
import com.shinibourne.dutchman.data.model.TmdbSeasonDto
import com.shinibourne.dutchman.data.model.TvShowDto
import com.shinibourne.dutchman.data.repository.StreamRepository
import com.shinibourne.dutchman.data.scraper.MediaQuery
import com.shinibourne.dutchman.data.scraper.ScraperRegistry
import com.shinibourne.dutchman.data.scraper.TorrentScraper
import com.shinibourne.dutchman.data.torrent.EpisodeTarget
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class TvPackRankingTest {
    private val tmdb = object : TmdbApi {
        override suspend fun getPopularMovies(page: Int) = TmdbPopularMoviesResponse(page, emptyList(), 1, 0)
        override suspend fun getPopularTvShows(page: Int) = TmdbPopularTvResponse(page, emptyList(), 1, 0)
        override suspend fun getMovieDetails(movieId: Int) = MovieDto(id = movieId, title = "Movie")
        override suspend fun getTvDetails(tvId: Int) = TvShowDto(id = tvId, name = "Show")
        override suspend fun getMovieExternalIds(movieId: Int) = ExternalIdsDto("tt0000001")
        override suspend fun getTvExternalIds(tvId: Int) = ExternalIdsDto("tt0000002")
        override suspend fun getTvSeason(tvId: Int, season: Int) = TmdbSeasonDto(seasonNumber = season)

        override suspend fun getMovieList(path: String, page: Int) =
            TmdbPopularMoviesResponse(page, emptyList(), 1, 0)

        override suspend fun getTvList(path: String, page: Int) =
            TmdbPopularTvResponse(page, emptyList(), 1, 0)

        override suspend fun searchMulti(query: String, page: Int, includeAdult: Boolean) =
            com.shinibourne.dutchman.data.model.TmdbSearchResponse()
    }

    private val noAddons = object : AddonApi {
        override suspend fun getStreams(url: String) = AddonStreamResponse(emptyList())
    }

    private fun option(hash: String, seeders: Int, pack: Boolean) = TorrentOption(
        hash, null, "1080p", null, seeders, hash, "fake", emptyList(), "https://fake", isPack = pack
    )

    private val scraper = object : TorrentScraper {
        override val id = "fake"
        override val supportsMovies = true
        override val supportsTv = true
        override suspend fun search(query: MediaQuery) =
            listOf(option("pack", 100, true), option("single", 40, false))
    }

    private val repo = StreamRepository(
        tmdb, noAddons, AddonRegistry(listOf("https://addon.test")), ScraperRegistry(listOf(scraper))
    )

    private fun order(options: List<TorrentOption>) =
        TorrentParser.rankForDevice(options, DeviceCodecCaps.OPTIMISTIC).map { it.infoHash }

    @Test
    fun tvPutsTheSingleFirstAndSetsTheTarget() = runBlocking {
        val result = repo.resolveTvTorrents(1, 2, 5)
        assertEquals(listOf("single", "pack"), order(result))
        assertEquals(List(2) { EpisodeTarget(5, 2, isTv = true) }, result.map { it.target })
    }

    @Test
    fun movieOrderIsUnchanged() = runBlocking {
        val result = repo.resolveMovieTorrents(1)
        assertEquals(listOf("pack", "single"), order(result))
        assertEquals(listOf(null, null), result.map { it.target })
    }
}
