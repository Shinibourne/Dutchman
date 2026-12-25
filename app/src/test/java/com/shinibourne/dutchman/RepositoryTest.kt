package com.shinibourne.dutchman.data.repository

import com.shinibourne.dutchman.data.addon.AddonApi
import com.shinibourne.dutchman.data.addon.AddonRegistry
import com.shinibourne.dutchman.data.scraper.ScraperRegistry
import com.shinibourne.dutchman.data.addon.AddonStream
import com.shinibourne.dutchman.data.addon.AddonStreamResponse
import com.shinibourne.dutchman.data.model.ExternalIdsDto
import com.shinibourne.dutchman.data.model.TmdbSeasonDto
import com.shinibourne.dutchman.data.api.TmdbApi
import com.shinibourne.dutchman.data.model.MovieDto
import com.shinibourne.dutchman.data.model.TmdbPopularMoviesResponse
import com.shinibourne.dutchman.data.model.TmdbPopularTvResponse
import com.shinibourne.dutchman.data.model.TvShowDto
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class RepositoryTest {

    private val fakeTmdbApi = object : TmdbApi {
        override suspend fun getPopularMovies(page: Int): TmdbPopularMoviesResponse {
            return TmdbPopularMoviesResponse(
                page = page,
                results = listOf(
                    MovieDto(id = 101, title = "Test Movie", overview = "Overview")
                ),
                totalPages = 1,
                totalResults = 1
            )
        }

        override suspend fun getPopularTvShows(page: Int): TmdbPopularTvResponse {
            return TmdbPopularTvResponse(
                page = page,
                results = listOf(
                    TvShowDto(id = 202, name = "Test TV Show", overview = "Overview")
                ),
                totalPages = 1,
                totalResults = 1
            )
        }

        override suspend fun getMovieDetails(movieId: Int): MovieDto {
            return MovieDto(id = movieId, title = "Detailed Movie", overview = "Full Overview")
        }

        override suspend fun getTvDetails(tvId: Int): TvShowDto {
            return TvShowDto(id = tvId, name = "Detailed TV Show", overview = "Full Overview")
        }

        override suspend fun getMovieExternalIds(movieId: Int) = ExternalIdsDto(imdbId = "tt$movieId")

        override suspend fun getTvExternalIds(tvId: Int) = ExternalIdsDto(imdbId = "tt$tvId")

        override suspend fun getTvSeason(tvId: Int, season: Int) = TmdbSeasonDto(seasonNumber = season)

        override suspend fun getMovieList(path: String, page: Int) =
            TmdbPopularMoviesResponse(page, emptyList(), 1, 0)

        override suspend fun getTvList(path: String, page: Int) =
            TmdbPopularTvResponse(page, emptyList(), 1, 0)

        override suspend fun searchMulti(query: String, page: Int, includeAdult: Boolean) =
            com.shinibourne.dutchman.data.model.TmdbSearchResponse()
    }

    private val fakeAddonApi = object : AddonApi {
        override suspend fun getStreams(url: String) = AddonStreamResponse(
            streams = listOf(
                AddonStream(
                    name = "Torrentio\n1080p",
                    title = "Test\n👤 10 💾 2 GB ⚙️ YTS",
                    infoHash = "aaaa",
                    fileIdx = null,
                    sources = listOf("tracker:udp://t.example:1337")
                )
            )
        ).also { lastUrl = url }
    }

    private var lastUrl: String? = null

    @Test
    fun testMovieRepository() = runBlocking {
        val repo = MovieRepository(fakeTmdbApi)
        val popular = repo.getPopularMovies()
        assertEquals(1, popular.results.size)
        assertEquals("Test Movie", popular.results[0].title)

        val detail = repo.getMovieDetails(101)
        assertEquals(101, detail.id)
        assertEquals("Detailed Movie", detail.title)
    }

    @Test
    fun testTvRepository() = runBlocking {
        val repo = TvRepository(fakeTmdbApi)
        val popular = repo.getPopularTvShows()
        assertEquals(1, popular.results.size)
        assertEquals("Test TV Show", popular.results[0].name)

        val detail = repo.getTvDetails(202)
        assertEquals(202, detail.id)
        assertEquals("Detailed TV Show", detail.name)
    }

    @Test
    fun testStreamRepository() = runBlocking {
        val repo = StreamRepository(fakeTmdbApi, fakeAddonApi, AddonRegistry(listOf("https://addon.test")), ScraperRegistry(emptyList()))
        val movie = repo.resolveMovieTorrents(101)
        assertEquals(1, movie.size)
        assertEquals("1080p", movie[0].quality)
        assertEquals("https://addon.test/stream/movie/tt101.json", lastUrl)

        repo.resolveTvTorrents(202, season = 2, episode = 5)
        assertEquals("https://addon.test/stream/series/tt202:2:5.json", lastUrl)
    }
}
