package com.shinibourne.dutchman.data.search

import com.shinibourne.dutchman.data.anime.AniListClient
import com.shinibourne.dutchman.data.anime.AnimeMedia
import com.shinibourne.dutchman.data.model.TmdbSearchResponse
import com.shinibourne.dutchman.data.repository.MovieRepository
import com.shinibourne.dutchman.presentation.state.LoadErrors
import com.shinibourne.dutchman.ui.screens.TMDB_IMAGE_BASE_URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** Asks TMDB and AniList at the same time. One source failing leaves the other's results intact. */
class SearchRepository(
    private val searchTmdb: suspend (String) -> TmdbSearchResponse,
    private val searchAnime: suspend (String) -> List<AnimeMedia>,
    private val imageBase: String = TMDB_IMAGE_BASE_URL
) {
    suspend fun search(query: String): SearchResults = coroutineScope {
        val media = async { section("TMDB") { SearchMapper.tmdbHits(searchTmdb(query), imageBase) } }
        val anime = async { section("AniList") { SearchMapper.animeHits(searchAnime(query)) } }
        SearchResults(media.await(), anime.await())
    }

    private suspend fun section(service: String, load: suspend () -> List<SearchHit>): Section =
        try {
            Section(load())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Section(error = LoadErrors.message(e, service, "$service search failed"))
        }

    companion object {
        fun live(): SearchRepository {
            val movies = MovieRepository()
            return SearchRepository({ movies.searchMulti(it) }, { AniListClient.shared.search(it) })
        }
    }
}
