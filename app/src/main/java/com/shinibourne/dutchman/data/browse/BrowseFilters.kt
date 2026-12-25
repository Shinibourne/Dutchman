package com.shinibourne.dutchman.data.browse

import com.shinibourne.dutchman.data.search.SearchFilter

/** The filter sheet's "Type". A null type means TMDB movies and TV together. */
enum class BrowseType(val label: String) {
    MOVIES("Movies"),
    TV("TV"),
    ANIME("Anime"),
    ASIA("Asia");

    /** The chip that goes with this type; there is none for Asia, which sits under "All". */
    fun chip(): SearchFilter = when (this) {
        MOVIES -> SearchFilter.MOVIES
        TV -> SearchFilter.TV
        ANIME -> SearchFilter.ANIME
        ASIA -> SearchFilter.ALL
    }

    companion object {
        fun fromChip(chip: SearchFilter): BrowseType? = when (chip) {
            SearchFilter.ALL -> null
            SearchFilter.MOVIES -> MOVIES
            SearchFilter.TV -> TV
            SearchFilter.ANIME -> ANIME
        }
    }
}

/** [from] and [to] are years, both inclusive; [from] is null for "Older". */
enum class Decade(val label: String, val from: Int?, val to: Int) {
    D2020("2020s", 2020, 2029),
    D2010("2010s", 2010, 2019),
    D2000("2000s", 2000, 2009),
    D1990("1990s", 1990, 1999),
    D1980("1980s", 1980, 1989),
    OLDER("Older", null, 1979);

    /** "yyyy-MM-dd" bounds, both inclusive. */
    fun dateRange(): Pair<String?, String> = from?.let { "$it-01-01" } to "$to-12-31"

    operator fun contains(year: Int): Boolean = year <= to && (from == null || year >= from)
}

enum class BrowseSort(val label: String) { POPULAR("Popular"), TOP_RATED("Top rated"), NEWEST("Newest") }

data class BrowseFilters(
    val type: BrowseType? = null,
    /** Genre names, as the chips show them. */
    val genres: Set<String> = emptySet(),
    val decade: Decade? = null,
    val sort: BrowseSort = BrowseSort.POPULAR
) {
    /** Any filter is set: the button gets its dot and an empty query browses. */
    val isActive: Boolean get() = this != BrowseFilters()

    /** Something that hides search results; the sort order alone does not. */
    val narrowsSearch: Boolean get() = type != null || genres.isNotEmpty() || decade != null

    /** What to browse when [chip] is selected and the sheet set no type. */
    fun effective(chip: SearchFilter): BrowseFilters =
        if (type != null) this else copy(type = BrowseType.fromChip(chip))
}
