package com.shinibourne.dutchman.browse

import com.shinibourne.dutchman.data.anime.AnimePage
import com.shinibourne.dutchman.data.asia.AsiaMedia
import com.shinibourne.dutchman.data.browse.BrowseApi
import com.shinibourne.dutchman.data.browse.BrowseFilters
import com.shinibourne.dutchman.data.browse.BrowsePage
import com.shinibourne.dutchman.data.browse.BrowseQueries
import com.shinibourne.dutchman.data.browse.BrowseRepository
import com.shinibourne.dutchman.data.browse.BrowseSort
import com.shinibourne.dutchman.data.browse.BrowseType
import com.shinibourne.dutchman.data.browse.Decade
import com.shinibourne.dutchman.data.browse.Genre
import com.shinibourne.dutchman.data.browse.GenreListDto
import com.shinibourne.dutchman.data.browse.SearchNarrowing
import com.shinibourne.dutchman.data.browse.TmdbGenres
import com.shinibourne.dutchman.data.model.TmdbSearchResponse
import com.shinibourne.dutchman.data.model.TmdbSearchResultDto
import com.shinibourne.dutchman.data.search.SearchGroup
import com.shinibourne.dutchman.data.search.SearchHit
import com.shinibourne.dutchman.data.search.SearchKind
import com.shinibourne.dutchman.data.search.SearchView
import com.shinibourne.dutchman.presentation.state.BrowseCoordinator
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BrowseTest {

    private val today = "2026-12-14"
    private val genres = TmdbGenres(
        movie = listOf(Genre(28, "Action"), Genre(27, "Horror"), Genre(878, "Science Fiction")),
        tv = listOf(Genre(10759, "Action & Adventure"), Genre(10765, "Sci-Fi & Fantasy"), Genre(10764, "Reality"))
    )

    private fun params(filters: BrowseFilters, media: AsiaMedia = AsiaMedia.MOVIE, ids: List<Int> = emptyList()) =
        BrowseQueries.tmdb(media, filters, ids, 2, today)

    private fun hit(kind: SearchKind, language: String? = null, year: String? = null, ids: List<Int> = emptyList(),
        names: List<String> = emptyList()) = SearchHit(kind, 1, "t", year, null, null, language, ids, names)

    @Test fun decadesGiveDateRanges() {
        assertEquals("2020-01-01" to "2029-12-31", Decade.D2020.dateRange())
        assertEquals("1980-01-01" to "1989-12-31", Decade.D1980.dateRange())
        assertEquals(null to "1979-12-31", Decade.OLDER.dateRange())
        assertTrue(2000 in Decade.D2000)
        assertTrue(2009 in Decade.D2000)
        assertFalse(2010 in Decade.D2000)
        assertTrue(1920 in Decade.OLDER)
    }

    @Test fun discoverParamsPerTypeAndSort() {
        val popular = params(BrowseFilters(BrowseType.MOVIES), ids = listOf(28, 27))
        assertEquals("popularity.desc", popular["sort_by"])
        assertEquals("28,27", popular["with_genres"])
        assertEquals("false", popular["include_adult"])
        assertEquals("2", popular["page"])
        assertNull(popular["with_original_language"])
        assertNull(popular["vote_count.gte"])

        val newest = BrowseFilters(BrowseType.TV, sort = BrowseSort.NEWEST)
        assertEquals("first_air_date.desc", params(newest, AsiaMedia.TV)["sort_by"])
        assertEquals(today, params(newest, AsiaMedia.TV)["first_air_date.lte"])

        val older = params(BrowseFilters(decade = Decade.D1990))
        assertEquals("1990-01-01", older["primary_release_date.gte"])
        assertEquals("1999-12-31", older["primary_release_date.lte"])
        // The current decade ends after today; "Newest" must not list unreleased titles.
        assertEquals(today, params(newest.copy(decade = Decade.D2020), AsiaMedia.TV)["first_air_date.lte"])
        assertEquals("2009-12-31", params(newest.copy(decade = Decade.D2000), AsiaMedia.TV)["first_air_date.lte"])
    }

    @Test fun asiaAsksForTheAsianLanguages() {
        val asia = params(BrowseFilters(BrowseType.ASIA))
        assertEquals("JP|KR|CN|TW|HK|TH", asia["with_origin_country"])
        assertEquals("16", asia["without_genres"])
        assertEquals(null, asia["with_original_language"])
    }

    @Test fun topRatedNeedsAMinimumOfVotes() {
        val top = params(BrowseFilters(BrowseType.MOVIES, sort = BrowseSort.TOP_RATED))
        assertEquals("vote_average.desc", top["sort_by"])
        assertEquals("200", top["vote_count.gte"])
        val anime = BrowseQueries.aniList(BrowseFilters(BrowseType.ANIME, sort = BrowseSort.TOP_RATED), today)
        assertEquals("type:ANIME,isAdult:false,popularity_greater:5000,sort:SCORE_DESC", anime)
    }

    @Test fun aniListFilterString() {
        assertEquals(
            "type:ANIME,isAdult:false,sort:POPULARITY_DESC",
            BrowseQueries.aniList(BrowseFilters(BrowseType.ANIME), today)
        )
        val filters = BrowseFilters(BrowseType.ANIME, setOf("Romance", "Comedy"), Decade.D2010)
        assertEquals(
            "type:ANIME,isAdult:false,genre_in:[\"Comedy\",\"Romance\"],startDate_greater:20091231," +
                "startDate_lesser:20200000,sort:POPULARITY_DESC",
            BrowseQueries.aniList(filters, today)
        )
        assertEquals(
            "type:ANIME,isAdult:false,startDate_lesser:20261215,sort:START_DATE_DESC",
            BrowseQueries.aniList(BrowseFilters(BrowseType.ANIME, sort = BrowseSort.NEWEST), today)
        )
    }

    private fun matches(hit: SearchHit, filters: BrowseFilters) = SearchNarrowing.matches(hit, filters, genres)

    @Test fun searchResultsAreFilteredByTypeGenreAndYear() {
        assertTrue(matches(hit(SearchKind.MOVIE), BrowseFilters(BrowseType.MOVIES)))
        assertFalse(matches(hit(SearchKind.TV), BrowseFilters(BrowseType.MOVIES)))

        val action = BrowseFilters(genres = setOf("Action"))
        assertTrue(matches(hit(SearchKind.MOVIE, ids = listOf(28)), action))
        assertTrue(matches(hit(SearchKind.TV, ids = listOf(10759)), action))
        assertTrue(matches(hit(SearchKind.ANIME, names = listOf("Action")), action))
        assertFalse(matches(hit(SearchKind.MOVIE, ids = listOf(27)), action))
        assertFalse(matches(hit(SearchKind.TV, ids = listOf(10759)), BrowseFilters(genres = setOf("Horror"))))

        val nineties = BrowseFilters(decade = Decade.D1990)
        assertTrue(matches(hit(SearchKind.MOVIE, year = "1999"), nineties))
        assertFalse(matches(hit(SearchKind.MOVIE, year = "2000"), nineties))
        assertFalse(matches(hit(SearchKind.MOVIE), nineties))
    }

    @Test fun asiaKeepsAsianLiveActionAndNonJapaneseAnimation() {
        val asia = BrowseFilters(BrowseType.ASIA)
        assertTrue(matches(hit(SearchKind.MOVIE, "ko"), asia))
        assertTrue(matches(hit(SearchKind.TV, "zh", ids = listOf(16)), asia))
        assertFalse(matches(hit(SearchKind.TV, "ja", ids = listOf(16)), asia))
        assertFalse(matches(hit(SearchKind.MOVIE, "en"), asia))
        assertFalse(matches(hit(SearchKind.ANIME), asia))
    }

    @Test fun narrowingDropsEmptyGroups() {
        val view = SearchView(
            listOf(SearchGroup("Movies & TV", listOf(hit(SearchKind.MOVIE))),
                SearchGroup("Anime", listOf(hit(SearchKind.ANIME)))),
            null, null
        )
        val narrowed = SearchNarrowing.apply(view, BrowseFilters(BrowseType.MOVIES), genres)
        assertEquals(listOf("Movies & TV"), narrowed.groups.map { it.title })
        assertEquals(view, SearchNarrowing.apply(view, BrowseFilters(sort = BrowseSort.NEWEST), genres))
    }

    private class FakeApi(val lists: TmdbGenres) : BrowseApi {
        val asked = mutableListOf<String>()
        var genreRequests = 0

        override suspend fun discover(media: String, params: Map<String, String>): TmdbSearchResponse {
            asked.add(media)
            val row = TmdbSearchResultDto(id = 1, title = "Film", name = "Show")
            return TmdbSearchResponse(results = listOf(row), totalPages = 3)
        }

        override suspend fun genres(media: String): GenreListDto {
            genreRequests++
            return GenreListDto(if (media == "movie") lists.movie else lists.tv)
        }
    }

    @Test fun repositoryMixesMoviesAndTvAndSkipsASideWithoutTheGenre() = runBlocking {
        val api = FakeApi(genres)
        val repository = BrowseRepository(api, { _, _ -> AnimePage(emptyList(), false) }, today = { today })

        val both = repository.load(BrowseFilters(genres = setOf("Action")), 1)
        assertEquals(listOf(SearchKind.MOVIE, SearchKind.TV), both.hits.map { it.kind })
        assertTrue(both.hasMore)

        api.asked.clear()
        repository.load(BrowseFilters(genres = setOf("Horror")), 3).let { assertFalse(it.hasMore) }
        assertEquals(listOf("movie"), api.asked)
        assertEquals(2, api.genreRequests) // one per list, then cached
    }

    @Test fun coordinatorPagesAndRestartsOnNewFilters() = runTest {
        val calls = mutableListOf<Pair<BrowseType?, Int>>()
        val coordinator = BrowseCoordinator(backgroundScope) { filters, page ->
            calls.add(filters.type to page)
            BrowsePage(listOf(SearchHit(SearchKind.MOVIE, page, "t", null, null, null)), page < 2)
        }
        coordinator.show(BrowseFilters(BrowseType.MOVIES))
        runCurrent()
        coordinator.loadMore()
        runCurrent()
        coordinator.loadMore() // past the last page
        runCurrent()
        assertEquals(listOf(1, 2), coordinator.state.value.items.map { it.id })

        coordinator.show(BrowseFilters(BrowseType.TV))
        runCurrent()
        assertEquals(listOf(1), coordinator.state.value.items.map { it.id })
        assertEquals(
            listOf(BrowseType.MOVIES to 1, BrowseType.MOVIES to 2, BrowseType.TV to 1),
            calls
        )
    }
}
