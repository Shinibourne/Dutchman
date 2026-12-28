package com.shinibourne.dutchman.search

import com.shinibourne.dutchman.data.anime.AnimeMedia
import com.shinibourne.dutchman.data.model.TmdbSearchResponse
import com.shinibourne.dutchman.data.model.TmdbSearchResultDto
import com.shinibourne.dutchman.data.search.SearchKind
import com.shinibourne.dutchman.data.search.SearchRepository
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchRepositoryTest {

    private val tmdb = TmdbSearchResponse(
        results = listOf(
            TmdbSearchResultDto(id = 1, mediaType = "movie", title = "Dune"),
            TmdbSearchResultDto(id = 2, mediaType = "person", name = "Someone")
        )
    )
    private val frieren = AnimeMedia(id = 10, english = "Frieren", romaji = null)

    @Test
    fun bothSourcesAreAskedAtTheSameTime() = runTest {
        // TMDB waits for AniList to start; asked one after the other, this would never finish.
        val anilistStarted = CompletableDeferred<Unit>()
        val repo = SearchRepository(
            searchTmdb = { anilistStarted.await(); tmdb },
            searchAnime = { anilistStarted.complete(Unit); listOf(frieren) }
        )
        val results = repo.search("fr")
        assertEquals(listOf(SearchKind.MOVIE), results.media.hits.map { it.kind })
        assertEquals(listOf(SearchKind.ANIME), results.anime.hits.map { it.kind })
        assertFalse(results.media.failed)
        assertFalse(results.anime.failed)
    }

    @Test
    fun aFailingSourceLeavesTheOtherIntact() = runTest {
        val animeDown = SearchRepository({ tmdb }, { throw IOException("AniList is down") })
        val a = animeDown.search("dune")
        assertEquals(listOf(1), a.media.hits.map { it.id })
        assertTrue(a.anime.failed)
        assertTrue(a.anime.hits.isEmpty())

        val tmdbDown = SearchRepository({ throw IOException("TMDB is down") }, { listOf(frieren) })
        val t = tmdbDown.search("frieren")
        assertTrue(t.media.failed)
        assertEquals(listOf(10), t.anime.hits.map { it.id })
    }

    @Test
    fun bothFailingStillAnswersWithTwoFailedSections() = runTest {
        val repo = SearchRepository({ throw IOException("x") }, { throw IOException("y") })
        val results = repo.search("zz")
        assertTrue(results.media.failed)
        assertTrue(results.anime.failed)
    }
}
