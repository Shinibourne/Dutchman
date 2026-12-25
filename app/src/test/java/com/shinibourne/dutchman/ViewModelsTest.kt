package com.shinibourne.dutchman.presentation.viewmodel

import androidx.lifecycle.SavedStateHandle
import com.shinibourne.dutchman.data.addon.AddonApi
import com.shinibourne.dutchman.data.addon.AddonRegistry
import com.shinibourne.dutchman.data.scraper.ScraperRegistry
import com.shinibourne.dutchman.data.addon.AddonStream
import com.shinibourne.dutchman.data.addon.AddonStreamResponse
import com.shinibourne.dutchman.data.model.ExternalIdsDto
import com.shinibourne.dutchman.data.model.TmdbSeasonDto
import com.shinibourne.dutchman.data.api.TmdbApi
import com.shinibourne.dutchman.data.device.DeviceCodecCaps
import com.shinibourne.dutchman.data.model.MovieDto
import com.shinibourne.dutchman.data.model.TmdbPopularMoviesResponse
import com.shinibourne.dutchman.data.model.TmdbPopularTvResponse
import com.shinibourne.dutchman.data.model.TvShowDto
import com.shinibourne.dutchman.data.repository.MovieRepository
import com.shinibourne.dutchman.data.repository.StreamRepository
import com.shinibourne.dutchman.data.repository.TvRepository
import com.shinibourne.dutchman.presentation.state.SourceRanker
import com.shinibourne.dutchman.presentation.state.UiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ViewModelsTest {

    private val testDispatcher = StandardTestDispatcher()

    private val fakeTmdbApi = object : TmdbApi {
        override suspend fun getPopularMovies(page: Int): TmdbPopularMoviesResponse {
            return TmdbPopularMoviesResponse(
                page = page,
                results = listOf(MovieDto(id = 1, title = "Popular Movie")),
                totalPages = 1,
                totalResults = 1
            )
        }

        override suspend fun getPopularTvShows(page: Int): TmdbPopularTvResponse {
            return TmdbPopularTvResponse(
                page = page,
                results = listOf(TvShowDto(id = 2, name = "Popular TV Show")),
                totalPages = 1,
                totalResults = 1
            )
        }

        override suspend fun getMovieDetails(movieId: Int): MovieDto {
            return MovieDto(id = movieId, title = "Movie $movieId Details")
        }

        override suspend fun getTvDetails(tvId: Int): TvShowDto {
            return TvShowDto(id = tvId, name = "TV $tvId Details")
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

    /** The extras never reach the network in these tests: every call fails and the sections hide. */
    private val extrasRepo = com.shinibourne.dutchman.data.extras.DetailExtrasRepository(
        object : com.shinibourne.dutchman.data.api.TmdbExtrasApi {
            override suspend fun getMovieExtras(movieId: Int, append: String) = throw java.io.IOException("offline")
            override suspend fun getTvExtras(tvId: Int, append: String) = throw java.io.IOException("offline")
            override suspend fun getCollection(collectionId: Int) = throw java.io.IOException("offline")
            override suspend fun getMovieSimilar(movieId: Int) = throw java.io.IOException("offline")
            override suspend fun getTvSimilar(tvId: Int) = throw java.io.IOException("offline")
        }
    )
    private val movieRepo = MovieRepository(fakeTmdbApi)
    private val tvRepo = TvRepository(fakeTmdbApi)
    // Ranking runs on the injected dispatcher (Dispatchers.Default in the app), so tests drive it like any other.
    private val sourceRanker = SourceRanker({ DeviceCodecCaps.OPTIMISTIC }, testDispatcher)
    private val streamRepo = StreamRepository(fakeTmdbApi, fakeAddonApi, AddonRegistry(listOf("https://addon.test")), ScraperRegistry(emptyList()))

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun testHomeViewModelLoadsParallelData() = runTest {
        val viewModel = HomeViewModel(movieRepo, tvRepo)
        testDispatcher.scheduler.advanceUntilIdle()

        val rows = viewModel.rows.value
        assertEquals(HomeRow.entries.toSet(), rows.keys)
        assertTrue(rows.values.none { it.loading || it.error != null })
        assertEquals(listOf("Popular Movie"), rows.getValue(HomeRow.MOVIE_POPULAR).items.map { it.title })
        assertEquals(listOf("Popular TV Show"), rows.getValue(HomeRow.TV_POPULAR).items.map { it.title })
    }

    @Test
    fun testMovieDetailViewModel() = runTest {
        val savedStateHandle = SavedStateHandle(mapOf("movieId" to 101))
        val viewModel = MovieDetailViewModel(savedStateHandle, movieRepo, streamRepo, sourceRanker, extrasRepo)

        testDispatcher.scheduler.advanceUntilIdle()

        val detailState = viewModel.detailState.value
        assertTrue(detailState is UiState.Success)
        assertEquals("Movie 101 Details", (detailState as UiState.Success).data.title)

        assertEquals(UiState.Idle, viewModel.streamState.value)

        viewModel.resolveStream()
        testDispatcher.scheduler.advanceUntilIdle()

        val streamState = viewModel.streamState.value
        assertTrue(streamState is UiState.Success)
        assertEquals("1080p", (streamState as UiState.Success).data[0].option.quality)
    }

    @Test
    fun testTvDetailViewModel() = runTest {
        val savedStateHandle = SavedStateHandle(mapOf("tvId" to 202, "season" to 2, "episode" to 5))
        val viewModel = TvDetailViewModel(savedStateHandle, tvRepo, streamRepo, sourceRanker, extrasRepo)

        testDispatcher.scheduler.advanceUntilIdle()

        val detailState = viewModel.detailState.value
        assertTrue(detailState is UiState.Success)
        assertEquals("TV 202 Details", (detailState as UiState.Success).data.name)

        assertEquals(2, viewModel.selectedSeason.value)
        assertEquals(5, viewModel.selectedEpisode.value)

        viewModel.resolveStream()
        testDispatcher.scheduler.advanceUntilIdle()

        val streamState = viewModel.streamState.value
        assertTrue(streamState is UiState.Success)
        assertEquals("1080p", (streamState as UiState.Success).data[0].option.quality)
    }
}
