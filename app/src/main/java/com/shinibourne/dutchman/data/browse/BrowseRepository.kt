package com.shinibourne.dutchman.data.browse

import com.shinibourne.dutchman.data.anime.AniListClient
import com.shinibourne.dutchman.data.anime.AnimePage
import com.shinibourne.dutchman.data.api.NetworkClient
import com.shinibourne.dutchman.data.asia.AsiaMedia
import com.shinibourne.dutchman.data.search.SearchHit
import com.shinibourne.dutchman.data.search.SearchMapper
import com.shinibourne.dutchman.presentation.state.SourceEmptyState
import com.shinibourne.dutchman.ui.screens.TMDB_IMAGE_BASE_URL
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

data class BrowsePage(val hits: List<SearchHit>, val hasMore: Boolean)

class BrowseRepository(
    private val api: BrowseApi,
    private val browseAnime: suspend (filter: String, page: Int) -> AnimePage,
    val genres: GenreCatalog = GenreCatalog { api.genres(it).genres },
    private val today: () -> String = { SourceEmptyState.today() },
    private val imageBase: String = TMDB_IMAGE_BASE_URL
) {
    /** Page [page] (from 1) of the titles matching [filters]. */
    suspend fun load(filters: BrowseFilters, page: Int): BrowsePage {
        val date = today()
        if (filters.type == BrowseType.ANIME) {
            val result = browseAnime(BrowseQueries.aniList(filters, date), page)
            return BrowsePage(SearchMapper.animeHits(result.items), result.hasNext)
        }
        val catalog = if (filters.genres.isEmpty()) null else genres.load()
        val wanted = when (filters.type) {
            BrowseType.MOVIES -> listOf(AsiaMedia.MOVIE)
            BrowseType.TV -> listOf(AsiaMedia.TV)
            else -> listOf(AsiaMedia.MOVIE, AsiaMedia.TV)
        }
        // A side that lacks one of the genres can't match; asking without it would show unrelated titles.
        val requests = wanted.mapNotNull { media ->
            val ids = filters.genres.map { name ->
                if (media == AsiaMedia.MOVIE) catalog?.movieId(name) else catalog?.tvId(name)
            }
            if (ids.any { it == null }) null else media to ids.filterNotNull()
        }
        val responses = coroutineScope {
            requests.map { (media, ids) ->
                async { media to api.discover(media.path, BrowseQueries.tmdb(media, filters, ids, page, date)) }
            }.awaitAll()
        }
        val lists = responses.map { (media, response) ->
            val typed = response.results.map { it.copy(mediaType = media.path) }
            SearchMapper.tmdbHits(response.copy(results = typed), imageBase)
        }
        var hits = interleave(lists)
        if (filters.type == BrowseType.ASIA) hits = hits.filterNot { it.isJapaneseAnimation }
        // TMDB serves no page past 500.
        val lastPage = minOf(responses.maxOfOrNull { it.second.totalPages } ?: 0, MAX_PAGE)
        return BrowsePage(hits, page < lastPage)
    }

    /** One from each list in turn, so movies and TV stay mixed in their own order. */
    private fun interleave(lists: List<List<SearchHit>>): List<SearchHit> =
        (0 until (lists.maxOfOrNull { it.size } ?: 0)).flatMap { i -> lists.mapNotNull { it.getOrNull(i) } }

    companion object {
        private const val MAX_PAGE = 500

        /** Shared, so the genre lists are fetched once per process. */
        val shared: BrowseRepository by lazy {
            BrowseRepository(NetworkClient.browseApi, { filter, page -> AniListClient.shared.browse(filter, page) })
        }
    }
}
