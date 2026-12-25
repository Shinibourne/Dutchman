package com.shinibourne.dutchman.data.search

/** One source's answer: [error] is set when it failed, and then [hits] is empty. */
data class Section(val hits: List<SearchHit> = emptyList(), val error: String? = null) {
    val failed: Boolean get() = error != null
}

/** Both sources' answers to one query. The filter chips only change what [view] shows; nothing is re-queried. */
data class SearchResults(val media: Section = Section(), val anime: Section = Section()) {

    fun view(filter: SearchFilter): SearchView {
        val showMedia = filter != SearchFilter.ANIME
        val showAnime = filter == SearchFilter.ALL || filter == SearchFilter.ANIME
        val relevant = (if (showMedia) 1 else 0) + (if (showAnime) 1 else 0)
        val mediaFailed = showMedia && media.failed
        val animeFailed = showAnime && anime.failed
        val failed = (if (mediaFailed) 1 else 0) + (if (animeFailed) 1 else 0)
        if (failed == relevant) {
            return SearchView(emptyList(), null, if (mediaFailed) media.error else anime.error)
        }
        val mediaHits = when (filter) {
            // AniList results open the anime page, which has better anime sources than a TMDB title. Movies and TV
            // keep the TMDB rows, so nothing is unreachable; a failed or empty anime section hides nothing.
            SearchFilter.ALL ->
                if (anime.hits.isNotEmpty()) media.hits.filterNot { it.isJapaneseAnimation } else media.hits
            SearchFilter.MOVIES -> media.hits.filter { it.kind == SearchKind.MOVIE }
            SearchFilter.TV -> media.hits.filter { it.kind == SearchKind.TV }
            SearchFilter.ANIME -> emptyList()
        }
        val groups = if (filter == SearchFilter.ALL) {
            listOf(SearchGroup("Movies & TV", mediaHits), SearchGroup("Anime", anime.hits))
        } else {
            listOf(SearchGroup(null, if (showAnime) anime.hits else mediaHits))
        }
        val notice = when {
            mediaFailed -> "Movies & TV results unavailable"
            animeFailed -> "Anime results unavailable"
            else -> null
        }
        return SearchView(groups.filter { it.hits.isNotEmpty() }, notice, null)
    }
}

/** A run of results under an optional header. */
data class SearchGroup(val title: String?, val hits: List<SearchHit>)

/**
 * What the screen shows for one filter. [error] is set when every source this filter needs failed;
 * [notice] when only some did. Otherwise [groups] holds the results, none empty.
 */
data class SearchView(val groups: List<SearchGroup>, val notice: String?, val error: String?) {
    val isEmpty: Boolean get() = error == null && groups.isEmpty()
}
