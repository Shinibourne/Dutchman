package com.shinibourne.dutchman.search

import com.shinibourne.dutchman.data.model.TmdbSearchResponse
import com.shinibourne.dutchman.data.model.TmdbSearchResultDto
import com.shinibourne.dutchman.data.search.SearchFilter
import com.shinibourne.dutchman.data.search.SearchHit
import com.shinibourne.dutchman.data.search.SearchKind
import com.shinibourne.dutchman.data.search.SearchMapper
import com.shinibourne.dutchman.data.search.SearchResults
import com.shinibourne.dutchman.data.search.Section
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchDedupeTest {
    private fun tmdb(kind: SearchKind, id: Int, language: String?, vararg genres: Int) =
        SearchHit(kind, id, "$kind $id", null, null, null, language, genres.toList())

    private val jaTv = tmdb(SearchKind.TV, 1, "ja", 16, 10759)
    private val jaFilm = tmdb(SearchKind.MOVIE, 2, "ja", 16, 14)
    private val liveActionJa = tmdb(SearchKind.TV, 3, "ja", 18)
    private val westernCartoon = tmdb(SearchKind.TV, 4, "en", 16, 35)
    private val frenchFilm = tmdb(SearchKind.MOVIE, 5, "fr", 18)
    private val anime = SearchHit(SearchKind.ANIME, 100, "Anime", null, null, null)

    private val media = Section(listOf(jaTv, jaFilm, liveActionJa, westernCartoon, frenchFilm))

    private fun ids(results: SearchResults, filter: SearchFilter) =
        results.view(filter).groups.flatMap { group -> group.hits.map { it.kind to it.id } }

    @Test
    fun hitIsJapaneseAnimationOnlyForJaAndGenre16() {
        assertTrue(jaTv.isJapaneseAnimation)
        assertTrue(jaFilm.isJapaneseAnimation)
        assertFalse(liveActionJa.isJapaneseAnimation)
        assertFalse(westernCartoon.isJapaneseAnimation)
        assertFalse(frenchFilm.isJapaneseAnimation)
        assertFalse(anime.copy(originalLanguage = "ja", genreIds = listOf(16)).isJapaneseAnimation)
        assertFalse(tmdb(SearchKind.TV, 6, null).isJapaneseAnimation)
    }

    @Test
    fun allHidesJapaneseAnimationWhenTheAnimeSectionHasResults() {
        val results = SearchResults(media, Section(listOf(anime)))
        assertEquals(
            listOf(SearchKind.TV to 3, SearchKind.TV to 4, SearchKind.MOVIE to 5, SearchKind.ANIME to 100),
            ids(results, SearchFilter.ALL)
        )
    }

    @Test
    fun allShowsEverythingWhenTheAnimeSectionIsEmpty() {
        val results = SearchResults(media, Section())
        assertEquals(
            listOf(SearchKind.TV to 1, SearchKind.MOVIE to 2, SearchKind.TV to 3, SearchKind.TV to 4, SearchKind.MOVIE to 5),
            ids(results, SearchFilter.ALL)
        )
    }

    @Test
    fun allShowsEverythingWhenTheAnimeSectionFailed() {
        val results = SearchResults(media, Section(error = "AniList search failed"))
        assertEquals(5, ids(results, SearchFilter.ALL).size)
    }

    @Test
    fun moviesAndTvChipsAlwaysKeepJapaneseAnimation() {
        val results = SearchResults(media, Section(listOf(anime)))
        assertEquals(listOf(SearchKind.MOVIE to 2, SearchKind.MOVIE to 5), ids(results, SearchFilter.MOVIES))
        assertEquals(
            listOf(SearchKind.TV to 1, SearchKind.TV to 3, SearchKind.TV to 4),
            ids(results, SearchFilter.TV)
        )
    }

    @Test
    fun animeChipIsUnchanged() {
        val results = SearchResults(media, Section(listOf(anime)))
        assertEquals(listOf(SearchKind.ANIME to 100), ids(results, SearchFilter.ANIME))
    }

    @Test
    fun allDropsTheMediaGroupWhenEveryTmdbHitWasDuplicated() {
        val results = SearchResults(Section(listOf(jaTv, jaFilm)), Section(listOf(anime)))
        assertEquals(listOf("Anime"), results.view(SearchFilter.ALL).groups.map { it.title })
    }

    @Test
    fun mapperKeepsLanguageAndGenres() {
        val response = TmdbSearchResponse(
            results = listOf(
                TmdbSearchResultDto(
                    id = 1, mediaType = "tv", name = "Frieren", originalLanguage = "ja", genreIds = listOf(16, 18)
                ),
                TmdbSearchResultDto(id = 2, mediaType = "movie", title = "Dune")
            )
        )
        val hits = SearchMapper.tmdbHits(response, "https://img")
        assertEquals("ja", hits[0].originalLanguage)
        assertEquals(listOf(16, 18), hits[0].genreIds)
        assertTrue(hits[0].isJapaneseAnimation)
        assertEquals(null, hits[1].originalLanguage)
        assertEquals(emptyList<Int>(), hits[1].genreIds)
    }
}
