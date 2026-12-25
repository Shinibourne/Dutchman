package com.shinibourne.dutchman.data.browse

import com.shinibourne.dutchman.data.asia.AsiaMedia
import com.shinibourne.dutchman.data.asia.AsiaQueries
import com.shinibourne.dutchman.data.asia.AsiaRow

object BrowseQueries {
    const val TOP_RATED_MIN_VOTES = 200
    const val ANIME_TOP_RATED_MIN_POPULARITY = 5000

    /**
     * Languages used to narrow typed search results to Asia (search hits don't always carry a country); TMDB writes
     * Cantonese as "cn". Matches the Asia tab's countries (JP, KR, CN, TW, HK, TH).
     */
    val ASIAN_LANGUAGES = listOf("ko", "ja", "zh", "cn", "th")

    /** `with_origin_country` for browsing Asia: the same countries as the Asia tab. */
    const val ASIAN_COUNTRIES = "JP|KR|CN|TW|HK|TH"
    private const val ANIMATION_GENRE = 16

    /** Query of `discover/{movie|tv}`. [today] is "yyyy-MM-dd"; [genreIds] must all match. */
    fun tmdb(
        media: AsiaMedia,
        filters: BrowseFilters,
        genreIds: List<Int>,
        page: Int,
        today: String
    ): Map<String, String> = buildMap {
        put("page", page.toString())
        put("include_adult", "false")
        if (genreIds.isNotEmpty()) put("with_genres", genreIds.distinct().joinToString(","))
        if (filters.type == BrowseType.ASIA) {
            // Like the Asia tab: by origin country, live action only (anime has its own type), unless the user picked
            // Animation as a genre.
            put("with_origin_country", ASIAN_COUNTRIES)
            if (ANIMATION_GENRE !in genreIds) put("without_genres", ANIMATION_GENRE.toString())
        }
        val row = when (filters.sort) {
            BrowseSort.POPULAR -> AsiaRow.POPULAR
            BrowseSort.TOP_RATED -> AsiaRow.TOP_RATED
            BrowseSort.NEWEST -> AsiaRow.NEW
        }
        putAll(AsiaQueries.sortParams(media, row, today, TOP_RATED_MIN_VOTES))
        filters.decade?.let { decade ->
            val date = AsiaQueries.dateField(media)
            val (from, to) = decade.dateRange()
            from?.let { put("$date.gte", it) }
            // "Newest" already stops at today, which is earlier than the end of the current decade.
            val newestLimit = get("$date.lte")
            put("$date.lte", if (newestLimit != null && newestLimit < to) newestLimit else to)
        }
    }

    /** The arguments of AniList's `media(...)`. [today] is "yyyy-MM-dd". */
    fun aniList(filters: BrowseFilters, today: String): String = buildList {
        add("type:ANIME")
        add("isAdult:false")
        val genres = filters.genres.filter { it in TmdbGenres.ANIME_GENRES }.sorted()
        if (genres.isNotEmpty()) add("genre_in:[${genres.joinToString(",") { "\"$it\"" }}]")
        // FuzzyDateInt is yyyymmdd and both comparisons are exclusive; month and day are 0 when unknown.
        val decade = filters.decade
        decade?.from?.let { add("startDate_greater:${(it - 1) * 10000 + 1231}") }
        var before = decade?.let { (it.to + 1) * 10000 }
        if (filters.sort == BrowseSort.NEWEST) {
            val tomorrow = today.replace("-", "").toInt() + 1
            before = minOf(before ?: tomorrow, tomorrow)
        }
        before?.let { add("startDate_lesser:$it") }
        when (filters.sort) {
            BrowseSort.POPULAR -> add("sort:POPULARITY_DESC")
            BrowseSort.TOP_RATED -> {
                add("popularity_greater:$ANIME_TOP_RATED_MIN_POPULARITY")
                add("sort:SCORE_DESC")
            }
            BrowseSort.NEWEST -> add("sort:START_DATE_DESC")
        }
    }.joinToString(",")
}
