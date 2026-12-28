package com.shinibourne.dutchman.search

import com.shinibourne.dutchman.data.search.SearchFilter
import com.shinibourne.dutchman.data.search.SearchHit
import com.shinibourne.dutchman.data.search.SearchKind
import com.shinibourne.dutchman.data.search.SearchResults
import com.shinibourne.dutchman.data.search.SearchRules
import com.shinibourne.dutchman.data.search.Section
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchResultsTest {

    private fun hit(kind: SearchKind, id: Int) = SearchHit(kind, id, "$kind $id", null, null, null)

    private val movie = hit(SearchKind.MOVIE, 1)
    private val show = hit(SearchKind.TV, 2)
    private val anime = hit(SearchKind.ANIME, 3)

    private val both = SearchResults(Section(listOf(movie, show)), Section(listOf(anime)))

    @Test
    fun allGroupsMoviesAndTvApartFromAnime() {
        val view = both.view(SearchFilter.ALL)
        assertEquals(listOf("Movies & TV", "Anime"), view.groups.map { it.title })
        assertEquals(listOf(movie, show), view.groups[0].hits)
        assertEquals(listOf(anime), view.groups[1].hits)
        assertNull(view.notice)
        assertNull(view.error)
    }

    @Test
    fun otherFiltersShowOneHeaderlessGroup() {
        assertEquals(listOf(listOf(movie)), both.view(SearchFilter.MOVIES).groups.map { it.hits })
        assertEquals(listOf(listOf(show)), both.view(SearchFilter.TV).groups.map { it.hits })
        assertEquals(listOf(listOf(anime)), both.view(SearchFilter.ANIME).groups.map { it.hits })
        assertEquals(listOf<String?>(null), both.view(SearchFilter.MOVIES).groups.map { it.title })
    }

    @Test
    fun emptyGroupsAreLeftOut() {
        val onlyAnime = SearchResults(Section(), Section(listOf(anime)))
        assertEquals(listOf("Anime"), onlyAnime.view(SearchFilter.ALL).groups.map { it.title })
        assertTrue(onlyAnime.view(SearchFilter.MOVIES).isEmpty)
        assertFalse(onlyAnime.view(SearchFilter.ANIME).isEmpty)
    }

    @Test
    fun oneSourceFailingKeepsTheOthersResultsAndAddsANote() {
        val animeDown = SearchResults(Section(listOf(movie)), Section(error = "AniList error"))
        val all = animeDown.view(SearchFilter.ALL)
        assertEquals("Anime results unavailable", all.notice)
        assertNull(all.error)
        assertEquals(listOf(movie), all.groups.single().hits)

        val mediaDown = SearchResults(Section(error = "TMDB error"), Section(listOf(anime)))
        val view = mediaDown.view(SearchFilter.ALL)
        assertEquals("Movies & TV results unavailable", view.notice)
        assertEquals(listOf(anime), view.groups.single().hits)
    }

    @Test
    fun aFailureOfASourceTheFilterDoesNotUseIsNotMentioned() {
        val animeDown = SearchResults(Section(listOf(movie)), Section(error = "AniList error"))
        val view = animeDown.view(SearchFilter.MOVIES)
        assertNull(view.notice)
        assertNull(view.error)
        assertEquals(listOf(movie), view.groups.single().hits)
    }

    @Test
    fun errorWhenEverySourceTheFilterNeedsFailed() {
        val bothDown = SearchResults(Section(error = "TMDB error"), Section(error = "AniList error"))
        assertEquals("TMDB error", bothDown.view(SearchFilter.ALL).error)
        assertEquals("TMDB error", bothDown.view(SearchFilter.TV).error)
        assertEquals("AniList error", bothDown.view(SearchFilter.ANIME).error)

        val animeDown = SearchResults(Section(listOf(movie)), Section(error = "AniList error"))
        assertEquals("AniList error", animeDown.view(SearchFilter.ANIME).error)
        assertFalse(animeDown.view(SearchFilter.ANIME).isEmpty)
    }

    @Test
    fun nothingFoundWithoutFailuresIsEmpty() {
        val view = SearchResults().view(SearchFilter.ALL)
        assertTrue(view.isEmpty)
        assertNull(view.notice)
    }

    @Test
    fun routeValuesMapBackToFilters() {
        SearchFilter.entries.forEach { assertEquals(it, SearchFilter.fromRoute(it.routeValue)) }
        assertEquals(SearchFilter.ALL, SearchFilter.fromRoute(null))
        assertEquals(SearchFilter.ALL, SearchFilter.fromRoute("nonsense"))
    }

    @Test
    fun queriesNeedTwoCharactersAfterTrimming() {
        assertFalse(SearchRules.isSearchable(""))
        assertFalse(SearchRules.isSearchable("a"))
        assertFalse(SearchRules.isSearchable("  a  "))
        assertTrue(SearchRules.isSearchable("ab"))
        assertTrue(SearchRules.isSearchable(" ab "))
        assertEquals("one piece", SearchRules.normalize("  one   piece "))
    }
}
