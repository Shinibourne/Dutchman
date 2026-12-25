package com.shinibourne.dutchman.scraper

import com.shinibourne.dutchman.data.addon.AddonApi
import com.shinibourne.dutchman.data.addon.AddonRegistry
import com.shinibourne.dutchman.data.addon.AddonStream
import com.shinibourne.dutchman.data.addon.AddonStreamResponse
import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.api.TmdbApi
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamRepositoryScrapersTest {

    private val tmdb = object : TmdbApi {
        override suspend fun getPopularMovies(page: Int) = TmdbPopularMoviesResponse(page, emptyList(), 1, 0)
        override suspend fun getPopularTvShows(page: Int) = TmdbPopularTvResponse(page, emptyList(), 1, 0)
        override suspend fun getMovieDetails(movieId: Int) =
            MovieDto(id = movieId, title = "Fight Club", releaseDate = "1999-10-15")
        override suspend fun getTvDetails(tvId: Int) =
            TvShowDto(id = tvId, name = "Breaking Bad", firstAirDate = "2008-01-20")
        override suspend fun getMovieExternalIds(movieId: Int) = ExternalIdsDto("tt0137523")
        override suspend fun getTvExternalIds(tvId: Int) = ExternalIdsDto("tt0903747")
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

    private val brokenAddon = object : AddonApi {
        override suspend fun getStreams(url: String): AddonStreamResponse = throw java.io.IOException("addon down")
    }

    private val goodAddon = object : AddonApi {
        override suspend fun getStreams(url: String) = AddonStreamResponse(
            listOf(AddonStream(name = "T\n1080p", title = "x\n👤 10 💾 1 GB ⚙️ A", infoHash = "aaaa"))
        )
    }

    private fun option(hash: String, seeders: Int) = TorrentOption(
        hash, null, "720p", null, seeders, hash, "fake", emptyList(), "https://fake"
    )

    private class FakeScraper(
        override val id: String,
        private val block: suspend () -> List<TorrentOption>
    ) : TorrentScraper {
        override val supportsMovies = true
        override val supportsTv = true
        override suspend fun search(query: MediaQuery) = block()
    }

    private fun repo(addons: AddonApi, vararg scrapers: TorrentScraper, timeoutMs: Long = 8_000) =
        StreamRepository(tmdb, addons, AddonRegistry(listOf("https://addon.test")),
            ScraperRegistry(scrapers.toList()), timeoutMs)

    @Test
    fun oneScraperFailingStillReturnsOtherResults() = runBlocking {
        val result = repo(
            noAddons,
            FakeScraper("bad") { throw java.io.IOException("challenge page") },
            FakeScraper("good") { listOf(option("bbbb", 5)) }
        ).resolveMovieTorrents(1)
        assertEquals(listOf("bbbb"), result.map { it.infoHash })
    }

    @Test
    fun failingAddonDoesNotSinkScraperResults() = runBlocking {
        val result = repo(brokenAddon, FakeScraper("good") { listOf(option("bbbb", 5)) })
            .resolveMovieTorrents(1)
        assertEquals(listOf("bbbb"), result.map { it.infoHash })
    }

    @Test
    fun addonsAndScrapersAreMergedAndRanked() = runBlocking {
        val result = repo(goodAddon, FakeScraper("s") { listOf(option("bbbb", 99), option("cccc", 0)) })
            .resolveMovieTorrents(1)
        // 1080p addon result first, then 720p scraper result; dead torrent dropped
        assertEquals(listOf("aaaa", "bbbb"), result.map { it.infoHash })
    }

    @Test
    fun slowScraperIsCutOffByTimeout() = runBlocking {
        val result = repo(
            noAddons,
            FakeScraper("slow") { delay(10_000); listOf(option("dddd", 1)) },
            FakeScraper("fast") { listOf(option("eeee", 2)) },
            timeoutMs = 200
        ).resolveMovieTorrents(1)
        assertEquals(listOf("eeee"), result.map { it.infoHash })
    }

    @Test
    fun disabledScraperIsNotRun() = runBlocking {
        val registry = ScraperRegistry(listOf(FakeScraper("off") { listOf(option("ffff", 1)) }))
        registry.setEnabled("off", false)
        val result = StreamRepository(tmdb, noAddons, AddonRegistry(listOf("https://addon.test")), registry)
            .resolveMovieTorrents(1)
        assertTrue(result.isEmpty())
    }

    @Test
    fun queryCarriesTitleYearAndEpisode() = runBlocking {
        var seen: MediaQuery? = null
        val probe = object : TorrentScraper {
            override val id = "probe"; override val supportsMovies = true; override val supportsTv = true
            override suspend fun search(query: MediaQuery): List<TorrentOption> { seen = query; return emptyList() }
        }
        repo(noAddons, probe).resolveTvTorrents(1, 2, 3)
        assertEquals(MediaQuery("tt0903747", "Breaking Bad", 2008, 2, 3), seen)
    }
}
