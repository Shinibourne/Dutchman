package com.shinibourne.dutchman.data.search

import java.util.Locale

enum class SearchKind { MOVIE, TV, ANIME }

/** TMDB's "Animation" genre id, shared by movies and TV. */
const val TMDB_ANIMATION_GENRE_ID = 16

/** The chips under the search field. [routeValue] is the `filter` argument of the search route. */
enum class SearchFilter(val label: String, val routeValue: String) {
    ALL("All", "all"),
    MOVIES("Movies", "movies"),
    TV("TV", "tv"),
    ANIME("Anime", "anime");

    companion object {
        fun fromRoute(value: String?): SearchFilter = entries.firstOrNull { it.routeValue == value } ?: ALL
    }
}

/** One search result, whichever source it came from. [id] is a TMDB id for movies and TV, an AniList id for anime. */
data class SearchHit(
    val kind: SearchKind,
    val id: Int,
    val title: String,
    /** Four digits, or null when the date is missing. */
    val year: String?,
    /** Out of 10; null when unrated. */
    val rating: Double?,
    val imageUrl: String?,
    /** TMDB `original_language` ("ja"); null for anime hits and when TMDB gave none. */
    val originalLanguage: String? = null,
    /** TMDB `genre_ids`; empty for anime hits and when TMDB gave none. */
    val genreIds: List<Int> = emptyList(),
    /** AniList genre names; empty for TMDB hits. */
    val genres: List<String> = emptyList()
) {
    /** A TMDB title that is Japanese animation: the same shows AniList lists, with worse anime sources. */
    val isJapaneseAnimation: Boolean
        get() = kind != SearchKind.ANIME && originalLanguage == "ja" && TMDB_ANIMATION_GENRE_ID in genreIds

    /** "2021 · ★ 7.8", either part left out when unknown; null when both are. */
    val subtitle: String?
        get() = listOfNotNull(year, rating?.let { "★ %.1f".format(Locale.ROOT, it) })
            .joinToString(" · ")
            .ifEmpty { null }
}

/** When a typed query becomes a request. */
object SearchRules {
    const val DEBOUNCE_MS = 400L
    const val MIN_LENGTH = 2

    /** Trimmed, with runs of whitespace collapsed. */
    fun normalize(raw: String): String = raw.trim().replace(Regex("\\s+"), " ")

    fun isSearchable(raw: String): Boolean = normalize(raw).length >= MIN_LENGTH
}
