package com.shinibourne.dutchman.asia

import com.shinibourne.dutchman.data.addon.AddonApi
import com.shinibourne.dutchman.data.addon.AddonRegistry
import com.shinibourne.dutchman.data.addon.AddonStreamResponse
import com.shinibourne.dutchman.data.anime.FeedItem
import com.shinibourne.dutchman.data.api.TmdbApi
import com.shinibourne.dutchman.data.asia.AlternativeTitleDto
import com.shinibourne.dutchman.data.asia.AlternativeTitlesDto
import com.shinibourne.dutchman.data.asia.AsiaApi
import com.shinibourne.dutchman.data.asia.AsiaChip
import com.shinibourne.dutchman.data.asia.AsiaMedia
import com.shinibourne.dutchman.data.asia.AsiaQueries
import com.shinibourne.dutchman.data.asia.AsiaRepository
import com.shinibourne.dutchman.data.asia.AsiaRow
import com.shinibourne.dutchman.data.asia.AsianTitles
import com.shinibourne.dutchman.data.asia.AsianTrackPolicy
import com.shinibourne.dutchman.data.asia.DiscoverItemDto
import com.shinibourne.dutchman.data.asia.DiscoverResponseDto
import com.shinibourne.dutchman.data.asia.KeywordCache
import com.shinibourne.dutchman.data.asia.KeywordDto
import com.shinibourne.dutchman.data.asia.KeywordResponseDto
import com.shinibourne.dutchman.data.asia.LiveActionFilter
import com.shinibourne.dutchman.data.asia.LiveActionQuery
import com.shinibourne.dutchman.data.asia.NyaaLiveActionSource
import com.shinibourne.dutchman.data.model.ExternalIdsDto
import com.shinibourne.dutchman.data.model.MovieDto
import com.shinibourne.dutchman.data.model.TmdbPopularMoviesResponse
import com.shinibourne.dutchman.data.model.TmdbPopularTvResponse
import com.shinibourne.dutchman.data.model.TmdbSeasonDto
import com.shinibourne.dutchman.data.model.TvShowDto
import com.shinibourne.dutchman.data.repository.StreamRepository
import com.shinibourne.dutchman.data.scraper.ScraperRegistry
import com.shinibourne.dutchman.data.torrent.EpisodeTarget
import com.shinibourne.dutchman.ui.player.TrackInfo
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.URLDecoder

private const val HASH = "0123456789abcdef0123456789abcdef01234567"

private class FakeAsiaApi(
    private val alternatives: List<AlternativeTitleDto> = emptyList()
) : AsiaApi {
    var keywordSearches = 0
    val discovers = mutableListOf<Pair<String, Map<String, String>>>()

    override suspend fun discover(media: String, params: Map<String, String>): DiscoverResponseDto {
        discovers += media to params
        return DiscoverResponseDto(
            page = 1,
            results = listOf(
                DiscoverItemDto(id = 1, name = "Kamen Rider X", originalName = "仮面ライダーX"),
                DiscoverItemDto(id = 2, title = "Same", originalTitle = "Same")
            ),
            totalPages = 900
        )
    }

    override suspend fun searchKeyword(query: String): KeywordResponseDto {
        keywordSearches++
        return KeywordResponseDto(listOf(KeywordDto(5, "tokusatsu hero"), KeywordDto(7, "Tokusatsu")))
    }

    override suspend fun alternativeTitles(media: String, id: Int) = AlternativeTitlesDto(results = alternatives)
}

private class MemoryCache(override var tokusatsuId: Int? = null) : KeywordCache

class AsiaTest {

    private fun query(chip: AsiaChip, media: AsiaMedia = AsiaMedia.MOVIE, row: AsiaRow = AsiaRow.POPULAR) =
        AsiaQueries.discover(media, chip, row, 2, "2026-12-04", tokusatsuId = 7)

    @Test fun discoverQueryPerChip() {
        val countries = mapOf(
            AsiaChip.ALL to "JP|KR|CN|TW|HK|TH",
            AsiaChip.JAPAN to "JP",
            AsiaChip.KOREA to "KR",
            AsiaChip.CHINA_TAIWAN to "CN|TW|HK",
            AsiaChip.THAILAND to "TH"
        )
        countries.forEach { (chip, expected) ->
            val params = query(chip)
            assertEquals(expected, params["with_origin_country"])
            assertEquals("16", params["without_genres"])
            assertEquals("2", params["page"])
            assertNull(params["with_keywords"])
        }
        val toku = query(AsiaChip.TOKUSATSU)
        assertEquals("7", toku["with_keywords"])
        assertNull(toku["with_origin_country"])
    }

    @Test fun discoverQueryPerRow() {
        assertEquals("popularity.desc", query(AsiaChip.ALL)["sort_by"])
        assertEquals("vote_average.desc", query(AsiaChip.ALL, row = AsiaRow.TOP_RATED)["sort_by"])
        val movies = query(AsiaChip.ALL, AsiaMedia.MOVIE, AsiaRow.NEW)
        assertEquals("primary_release_date.desc", movies["sort_by"])
        assertEquals("2026-12-04", movies["primary_release_date.lte"])
        val tv = query(AsiaChip.ALL, AsiaMedia.TV, AsiaRow.NEW)
        assertEquals("first_air_date.desc", tv["sort_by"])
        assertEquals("2026-12-04", tv["first_air_date.lte"])
    }

    @Test fun tokusatsuKeywordIsCachedInMemoryAndStore() = runBlocking {
        val api = FakeAsiaApi()
        val cache = MemoryCache()
        val repository = AsiaRepository(api, cache)
        assertEquals(7, repository.tokusatsuKeywordId())
        assertEquals(7, repository.tokusatsuKeywordId())
        assertEquals(7, cache.tokusatsuId)
        assertEquals(7, AsiaRepository(api, cache).tokusatsuKeywordId())
        assertEquals(1, api.keywordSearches)
    }

    @Test fun repositoryMapsTitlesAndCapsPages() = runBlocking {
        val api = FakeAsiaApi()
        val page = AsiaRepository(api, MemoryCache()).load(AsiaMedia.TV, AsiaChip.TOKUSATSU, AsiaRow.POPULAR, 1, "2026-12-04")
        assertEquals("tv", api.discovers.single().first)
        assertEquals("7", api.discovers.single().second["with_keywords"])
        assertEquals(listOf("仮面ライダーX", null), page.items.map { it.originalTitle })
        assertEquals(500, page.totalPages)
    }

    @Test fun alternativeTitlesKeepLatinFromAsianCountries() {
        val titles = AsianTitles.select(
            "Parasite", "기생충",
            listOf(
                AlternativeTitleDto("KR", "Gisaengchung"),
                AlternativeTitleDto("KR", "기생충 흑백판"),
                AlternativeTitleDto("JP", "パラサイト"),
                AlternativeTitleDto("FR", "Parasite (VF)"),
                AlternativeTitleDto("CN", "Jì shēng chóng"),
                AlternativeTitleDto("TW", "parasite")
            )
        )
        assertEquals(listOf("Parasite", "기생충", "Gisaengchung", "Jì shēng chóng"), titles)
        assertFalse(AsianTitles.isLatin("123"))
    }

    private fun item(title: String) = FeedItem(title, HASH, 1_000L, 5)

    private fun accepted(query: LiveActionQuery, vararg names: String): List<String> =
        LiveActionFilter.filter(names.map(::item), query, listOf(query.title), "https://nyaa.si").map { it.label }

    private val rider = LiveActionQuery(1, "Kamen Rider X", "仮面ライダーX", 1974, season = 1, episode = 12)

    @Test fun seasonlessTokusatsuReleaseMatchesEpisodeNumber() {
        val names = arrayOf(
            "[TV-Nihon] Kamen Rider X - 12",
            "[TV-Nihon] Kamen Rider X - 13",
            "[TV-Nihon] Kamen Rider V3 - 12",
            "Kamen Rider X S02E12"
        )
        assertEquals(listOf(names[0]), accepted(rider, *names))
        val option = LiveActionFilter.filter(listOf(item(names[0])), rider, listOf(rider.title), "x").single()
        assertEquals(EpisodeTarget(12, 1), option.target)
        assertEquals("Nyaa", option.source)
    }

    @Test fun seasonlessReleaseOnlyMatchesSeasonOne() {
        assertTrue(accepted(rider.copy(season = 2), "[TV-Nihon] Kamen Rider X - 12").isEmpty())
    }

    @Test fun releaseWithoutEpisodeNumberNeedsABatchMarker() {
        val zeztz = LiveActionQuery(1, "Kamen Rider Zeztz", null, 2025, season = 1, episode = 5)
        assertTrue(
            accepted(
                zeztz,
                "[EiGo] Kamen Rider Zeztz - Farewell Mission (Director's Cut)",
                "[EiGo] Kamen Rider Zeztz (Director's Cut)",
                "[EiGo] Kamen Rider Zeztz V-Cinema [1080p]"
            ).isEmpty()
        )
        val packs = arrayOf(
            "Kamen Rider Zeztz Batch",
            "Kamen Rider Zeztz Complete [1080p]",
            "Kamen Rider Zeztz S01 [1080p]",
            "Kamen Rider Zeztz 01-12"
        )
        assertEquals(packs.toList(), accepted(zeztz, *packs))
    }

    @Test fun statedSeasonMustMatch() {
        val first = LiveActionQuery(1, "Alice in Borderland", null, 2020, season = 1, episode = 5)
        val names = arrayOf(
            "Alice.in.Borderland.S01E05.1080p.NF.WEB-DL.mkv",
            "Alice in Borderland 2020 S01E05 720p",
            "Alice in Borderland S01E06 720p",
            "Alice in Wonderland S01E05"
        )
        assertEquals(listOf(names[0], names[1]), accepted(first, *names))
        assertTrue(accepted(first.copy(season = 2), names[0]).isEmpty())
    }

    @Test fun movieReleasesWithYearsAndTags() {
        val movie = LiveActionQuery(1, "Parasite", "기생충", 2019)
        val names = arrayOf(
            "Parasite.2019.KOREAN.1080p.BluRay.x264",
            "Parasite (2019) [1080p]",
            "Parasite (1982) [1080p]",
            "Parasite Eve 1080p"
        )
        assertEquals(listOf(names[0], names[1]), accepted(movie, *names))
    }

    private fun rss(title: String) =
        """<rss xmlns:nyaa="https://nyaa.si/xmlns/nyaa"><channel><item><title>$title</title>
           <nyaa:infoHash>$HASH</nyaa:infoHash><nyaa:seeders>9</nyaa:seeders></item></channel></rss>"""

    @Test fun sourceQueriesTitlesAndSurvivesOneFailure() = runBlocking {
        val urls = mutableListOf<String>()
        val api = FakeAsiaApi(listOf(AlternativeTitleDto("JP", "Kamen Raida X")))
        val source = NyaaLiveActionSource({ api }) { url ->
            synchronized(urls) { urls += url }
            if ("S01E12" in url) throw IOException("busy")
            rss("[TV-Nihon] Kamen Rider X - 12")
        }
        assertEquals(1, source.search(rider).size)
        assertTrue(urls.all { it.startsWith("https://nyaa.si/?page=rss&f=0&c=4_1&q=") })
        val asked = urls.map { URLDecoder.decode(it.substringAfter("&q="), "UTF-8") }
        assertTrue("Kamen Rider X 12" in asked)
        assertTrue("Kamen Rider X S01E12" in asked)
        assertTrue("Kamen Raida X 12" in asked)
    }

    private fun tmdb(country: String) = object : TmdbApi {
        override suspend fun getPopularMovies(page: Int) = TmdbPopularMoviesResponse(page, emptyList(), 1, 0)
        override suspend fun getPopularTvShows(page: Int) = TmdbPopularTvResponse(page, emptyList(), 1, 0)
        override suspend fun getMovieDetails(movieId: Int) =
            MovieDto(id = movieId, title = "Parasite", releaseDate = "2019-05-30", originCountry = listOf(country))
        override suspend fun getTvDetails(tvId: Int) = TvShowDto(id = tvId, name = "x")
        override suspend fun getMovieExternalIds(movieId: Int) = ExternalIdsDto(null)
        override suspend fun getTvExternalIds(tvId: Int) = ExternalIdsDto(null)
        override suspend fun getTvSeason(tvId: Int, season: Int) = TmdbSeasonDto(seasonNumber = season)

        override suspend fun getMovieList(path: String, page: Int) =
            TmdbPopularMoviesResponse(page, emptyList(), 1, 0)

        override suspend fun getTvList(path: String, page: Int) =
            TmdbPopularTvResponse(page, emptyList(), 1, 0)

        override suspend fun searchMulti(query: String, page: Int, includeAdult: Boolean) =
            com.shinibourne.dutchman.data.model.TmdbSearchResponse()
    }

    private val noAddon = object : AddonApi {
        override suspend fun getStreams(url: String): AddonStreamResponse = error("needs an IMDb id")
    }

    private fun repository(country: String) = StreamRepository(
        tmdb(country), noAddon, AddonRegistry(listOf("https://addon.test")), ScraperRegistry(emptyList()),
        liveAction = NyaaLiveActionSource({ FakeAsiaApi() }) { rss("Parasite (2019) 1080p") }
    )

    @Test fun missingImdbIdStillSearchesNyaaForAsianTitles() = runBlocking {
        assertEquals(1, repository("KR").resolveMovieTorrents(1).size)
        assertTrue(repository("US").resolveMovieTorrents(1).isEmpty())
    }

    private fun track(id: String, label: String, language: String?) = TrackInfo(id, label, language, false)

    @Test fun asianAudioDefaultsToOriginalLanguage() {
        val tracks = listOf(
            track("1", "English", "eng"),
            track("2", "Korean commentary", "kor"),
            track("3", "Stereo", "kor"),
            track("4", "Cantonese", null),
            track("5", "Mandarin", "chi")
        )
        assertEquals("3", AsianTrackPolicy.audio(tracks, "ko")?.id)
        assertEquals("4", AsianTrackPolicy.audio(tracks, "cn")?.id)
        assertEquals("5", AsianTrackPolicy.audio(tracks, "zh")?.id)
        assertNull(AsianTrackPolicy.audio(tracks, "th"))
        assertNull(AsianTrackPolicy.audio(tracks, null))
    }
}
