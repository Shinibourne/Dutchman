package com.shinibourne.dutchman.data.asia

import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.anime.AnimeHttp
import com.shinibourne.dutchman.data.anime.AnimeNameParser
import com.shinibourne.dutchman.data.anime.AnimeOptions
import com.shinibourne.dutchman.data.anime.AnimeTitles
import com.shinibourne.dutchman.data.anime.FeedItem
import com.shinibourne.dutchman.data.anime.NyaaRssParser
import com.shinibourne.dutchman.data.api.NetworkClient
import com.shinibourne.dutchman.data.torrent.EpisodeTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.net.URLEncoder
import java.util.Locale

/** [season] and [episode] are both set for TV, both null for movies. */
data class LiveActionQuery(
    val tmdbId: Int,
    val title: String,
    val originalTitle: String?,
    val year: Int?,
    val season: Int? = null,
    val episode: Int? = null
) {
    val isTv: Boolean get() = season != null && episode != null
}

object AsianTitles {
    private val alternativeCountries = setOf("JP", "KR", "CN", "TW")

    /** True when [text] has letters and all of them are Latin script. */
    fun isLatin(text: String): Boolean {
        var letters = false
        var i = 0
        while (i < text.length) {
            val code = text.codePointAt(i)
            if (Character.isLetter(code)) {
                // Full-width forms count as Latin script but never appear in release names.
                if (Character.UnicodeScript.of(code) != Character.UnicodeScript.LATIN || code >= 0xFF00) return false
                letters = true
            }
            i += Character.charCount(code)
        }
        return letters
    }

    /** English title, original title, then the romanized alternatives. */
    fun select(title: String, originalTitle: String?, alternatives: List<AlternativeTitleDto>): List<String> {
        val romanized = alternatives
            .filter { it.country in alternativeCountries }
            .mapNotNull { it.title?.trim() }
            .filter(::isLatin)
        return (listOfNotNull(title, originalTitle) + romanized)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
    }
}

object LiveActionFilter {
    /** Upper-case scene tags the anime parser does not treat as technical. */
    private val sceneTags = Regex("""(?<![A-Za-z0-9])(KOREAN|JAPANESE|CHINESE|THAI|HDTV|NF|AMZN|DSNP|REPACK|PROPER)(?![A-Za-z0-9])""")
    private val extension = Regex("""(?i)\.(mkv|mp4|m4v|avi|mov|webm|ts|m2ts)$""")
    private val bracketedYear = Regex("""[\(\[]((?:19|20)\d{2})[\)\]]""")

    /**
     * Drops what would otherwise be read as part of the title or as an episode number: the release year ("Title.2019"
     * would be episode 2019) and scene tags.
     */
    fun clean(name: String, year: Int?): String {
        var text = extension.replace(name.trim(), "")
        // Dotted scene names: removing a tag would add a space, and the parser then keeps the dots.
        if (' ' !in text) text = text.replace('.', ' ').replace('_', ' ')
        text = sceneTags.replace(text, " ")
        if (year != null) {
            // Not at the very start, where a year is the title itself.
            for (y in year - 1..year + 1) {
                text = text.replace(Regex("""(?<=[ ._])[\(\[]?$y[\)\]]?(?![A-Za-z0-9])"""), " ")
            }
        }
        return text.replace(Regex(" {2,}"), " ").trim()
    }

    fun filter(items: List<FeedItem>, query: LiveActionQuery, titles: List<String>, baseUrl: String): List<TorrentOption> =
        items.mapNotNull { item ->
            val stated = bracketedYear.findAll(item.title).map { it.groupValues[1].toInt() }.toList()
            val year = query.year
            // A movie stating another year is a different film with the same name.
            if (!query.isTv && year != null && stated.isNotEmpty() && stated.none { it in year - 1..year + 1 }) {
                return@mapNotNull null
            }
            val release = AnimeNameParser.parse(clean(item.title, year))
            // A stated season must be the wanted one. Without one (tokusatsu "Title - 12"), only season 1 is accepted:
            // a season 2+ request would otherwise match season 1 files with the same episode number.
            if (query.isTv && release.season != null && release.season != query.season) return@mapNotNull null
            if (query.isTv && release.season == null && (query.season ?: 1) > 1) return@mapNotNull null
            if (!AnimeTitles.accepts(release.copy(season = null), titles, query.episode, null)) return@mapNotNull null
            AnimeOptions.toOption(item, release, "Nyaa", baseUrl)
                .copy(target = query.episode?.let { EpisodeTarget(it, query.season) })
        }
}

/** Nyaa's "Live Action - English-translated" category, searched by title. */
class NyaaLiveActionSource(
    private val api: () -> AsiaApi = { NetworkClient.asiaApi },
    private val fetch: suspend (String) -> String = AnimeHttp::getText
) {
    val id = "nyaa-live"

    /** Throws only when every search failed. */
    suspend fun search(query: LiveActionQuery): List<TorrentOption> = coroutineScope {
        val titles = AsianTitles.select(query.title, query.originalTitle, alternatives(query))
        val attempts = queries(query, titles).map { q ->
            async {
                try {
                    Result.success(NyaaRssParser.parse(fetch(url(q))))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }
        }.awaitAll()
        if (attempts.isNotEmpty() && attempts.all { it.isFailure }) throw attempts.first().exceptionOrNull()!!
        val items = attempts.flatMap { it.getOrDefault(emptyList()) }.distinctBy { it.infoHash }
        LiveActionFilter.filter(items, query, titles, BASE)
    }

    /** The search still works with the two TMDB titles when this lookup fails. */
    private suspend fun alternatives(query: LiveActionQuery): List<AlternativeTitleDto> = try {
        api().alternativeTitles(if (query.isTv) "tv" else "movie", query.tmdbId).all
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        emptyList()
    }

    companion object {
        const val BASE = "https://nyaa.si/?page=rss&f=0&c=4_1"
        /** Keeps the number of requests per search small. */
        private const val MAX_QUERY_TITLES = 4

        fun url(q: String): String = "$BASE&q=${URLEncoder.encode(q, "UTF-8")}"

        fun queries(query: LiveActionQuery, titles: List<String>): List<String> =
            titles.take(MAX_QUERY_TITLES).flatMap { title ->
                if (query.isTv) {
                    listOf(
                        "$title %02d".format(Locale.ROOT, query.episode),
                        "$title S%02dE%02d".format(Locale.ROOT, query.season, query.episode)
                    )
                } else {
                    listOfNotNull(title, query.year?.let { "$title $it" })
                }
            }.distinct()
    }
}
