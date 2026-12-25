package com.shinibourne.dutchman.data.browse

import com.shinibourne.dutchman.data.search.SearchHit
import com.shinibourne.dutchman.data.search.SearchKind
import com.shinibourne.dutchman.data.search.SearchView

/** Filters applied on the device to search results, which TMDB and AniList search can't filter. */
object SearchNarrowing {

    fun matches(hit: SearchHit, filters: BrowseFilters, genres: TmdbGenres?): Boolean {
        val typeOk = when (filters.type) {
            null -> true
            BrowseType.MOVIES -> hit.kind == SearchKind.MOVIE
            BrowseType.TV -> hit.kind == SearchKind.TV
            BrowseType.ANIME -> hit.kind == SearchKind.ANIME
            BrowseType.ASIA -> hit.kind != SearchKind.ANIME &&
                hit.originalLanguage in BrowseQueries.ASIAN_LANGUAGES && !hit.isJapaneseAnimation
        }
        if (!typeOk) return false
        filters.decade?.let { decade ->
            val year = hit.year?.toIntOrNull() ?: return false
            if (year !in decade) return false
        }
        return filters.genres.all { name ->
            when (hit.kind) {
                SearchKind.ANIME -> (if (name == "Science Fiction") "Sci-Fi" else name) in hit.genres
                SearchKind.MOVIE -> genres?.movieId(name)?.let { it in hit.genreIds } == true
                SearchKind.TV -> genres?.tvId(name)?.let { it in hit.genreIds } == true
            }
        }
    }

    /** [view] without the hits [filters] rule out, and without the groups that leaves empty. */
    fun apply(view: SearchView, filters: BrowseFilters, genres: TmdbGenres?): SearchView =
        if (!filters.narrowsSearch) view
        else view.copy(
            groups = view.groups
                .map { group -> group.copy(hits = group.hits.filter { matches(it, filters, genres) }) }
                .filter { it.hits.isNotEmpty() }
        )
}
