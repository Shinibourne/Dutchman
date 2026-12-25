package com.shinibourne.dutchman.data.asia

import android.content.Context

enum class AsiaMedia(val path: String, val label: String) { MOVIE("movie", "Movies"), TV("tv", "TV") }

/** [countries] is the TMDB `with_origin_country` value; null for Tokusatsu, which is found by keyword. */
enum class AsiaChip(val label: String, val countries: String?) {
    ALL("All", "JP|KR|CN|TW|HK|TH"),
    JAPAN("Japan", "JP"),
    KOREA("Korea", "KR"),
    CHINA_TAIWAN("China & Taiwan", "CN|TW|HK"),
    THAILAND("Thailand", "TH"),
    TOKUSATSU("Tokusatsu", null)
}

enum class AsiaRow(val label: String) { POPULAR("Crew favourites"), TOP_RATED("Legendary treasure"), NEW("Fresh into port") }

object AsianOrigin {
    private val countries = setOf("JP", "KR", "CN", "TW", "HK", "TH")

    fun isAsian(originCountry: List<String>?): Boolean = originCountry.orEmpty().any { it in countries }
}

object AsiaQueries {
    private const val ANIMATION_GENRE = "16"

    /** Query of `discover/{movie|tv}`. [today] is "yyyy-MM-dd"; [tokusatsuId] is required for the Tokusatsu chip. */
    fun discover(
        media: AsiaMedia,
        chip: AsiaChip,
        row: AsiaRow,
        page: Int,
        today: String,
        tokusatsuId: Int? = null
    ): Map<String, String> = buildMap {
        put("page", page.toString())
        put("include_adult", "false")
        put("without_genres", ANIMATION_GENRE)
        val countries = chip.countries
        if (countries != null) put("with_origin_country", countries)
        else put("with_keywords", requireNotNull(tokusatsuId).toString())
        putAll(sortParams(media, row, today, if (chip == AsiaChip.TOKUSATSU) 5 else 50))
    }

    /** The release-date field of `discover/{movie|tv}`. */
    fun dateField(media: AsiaMedia): String =
        if (media == AsiaMedia.MOVIE) "primary_release_date" else "first_air_date"

    /** Ordering of a discover query; [minVotes] applies to [AsiaRow.TOP_RATED] only. */
    fun sortParams(media: AsiaMedia, row: AsiaRow, today: String, minVotes: Int): Map<String, String> = when (row) {
        AsiaRow.POPULAR -> mapOf("sort_by" to "popularity.desc")
        // Without a floor, titles with a single 10/10 vote lead the list.
        AsiaRow.TOP_RATED -> mapOf("sort_by" to "vote_average.desc", "vote_count.gte" to minVotes.toString())
        AsiaRow.NEW -> {
            val date = dateField(media)
            mapOf("sort_by" to "$date.desc", "$date.lte" to today)
        }
    }
}

interface KeywordCache {
    var tokusatsuId: Int?
}

class PrefsKeywordCache(context: Context) : KeywordCache {
    private val prefs = context.applicationContext.getSharedPreferences("asia", Context.MODE_PRIVATE)

    override var tokusatsuId: Int?
        get() = prefs.getInt(KEY, -1).takeIf { it > 0 }
        set(value) {
            prefs.edit().putInt(KEY, value ?: -1).apply()
        }

    private companion object {
        const val KEY = "tokusatsu_keyword_id"
    }
}

data class AsiaTitle(
    val id: Int,
    val title: String,
    /** Null when it is the same as [title]. */
    val originalTitle: String?,
    val posterPath: String?,
    val voteAverage: Double? = null,
    val backdropPath: String? = null
)

data class AsiaPage(val items: List<AsiaTitle>, val page: Int, val totalPages: Int)

class AsiaRepository(
    private val api: AsiaApi,
    private val cache: KeywordCache
) {
    private var tokusatsuId: Int? = null

    /** Memory, then [cache], then TMDB. */
    suspend fun tokusatsuKeywordId(): Int? {
        tokusatsuId?.let { return it }
        val id = cache.tokusatsuId ?: api.searchKeyword(TOKUSATSU).results.let { found ->
            (found.firstOrNull { it.name.equals(TOKUSATSU, ignoreCase = true) } ?: found.firstOrNull())?.id
        }?.also { cache.tokusatsuId = it }
        tokusatsuId = id
        return id
    }

    suspend fun load(media: AsiaMedia, chip: AsiaChip, row: AsiaRow, page: Int, today: String): AsiaPage {
        val keyword = if (chip == AsiaChip.TOKUSATSU) {
            tokusatsuKeywordId() ?: return AsiaPage(emptyList(), page, page)
        } else null
        val response = api.discover(media.path, AsiaQueries.discover(media, chip, row, page, today, keyword))
        val items = response.results.mapNotNull { dto ->
            val title = dto.title ?: dto.name ?: return@mapNotNull null
            val original = dto.originalTitle ?: dto.originalName
            AsiaTitle(dto.id, title, original?.takeIf { it.isNotBlank() && it != title }, dto.posterPath, dto.voteAverage, dto.backdropPath)
        }
        // TMDB serves no page past 500.
        return AsiaPage(items, page, minOf(response.totalPages, MAX_PAGE))
    }

    private companion object {
        const val TOKUSATSU = "tokusatsu"
        const val MAX_PAGE = 500
    }
}
