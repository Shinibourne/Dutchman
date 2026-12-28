package com.shinibourne.dutchman.data.scraper

import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.addon.TorrentParser
import com.shinibourne.dutchman.data.api.NetworkClient
import java.net.URLEncoder

object ApibayParser {
    private const val ZERO_HASH = "0000000000000000000000000000000000000000"

    /** Keeps only rows matching [query]: movies by IMDb id (else title + year), TV by SxxEyy. */
    fun parse(items: List<ApibayItem>, query: MediaQuery): List<TorrentOption> =
        items.filter { isReal(it) && matches(it, query) }.mapNotNull(::toOption)

    private fun isReal(i: ApibayItem): Boolean =
        i.id != "0" && !i.infoHash.isNullOrBlank() && i.infoHash != ZERO_HASH && !i.name.isNullOrBlank()

    private fun matches(i: ApibayItem, q: MediaQuery): Boolean {
        val name = i.name.orEmpty()
        val imdb = i.imdb.orEmpty()
        if (imdb.isNotBlank() && !imdb.equals(q.imdbId, ignoreCase = true)) return false
        if (q.isTv) {
            return ScraperText.episodeOf(name) == (q.season to q.episode) &&
                ScraperText.startsWithAnyTitleKey(name, q.title)
        }
        if (imdb.equals(q.imdbId, ignoreCase = true)) return true
        return ScraperText.startsWithTitle(name, q.title) &&
            (q.year == null || ScraperText.hasYear(name, q.year))
    }

    private fun toOption(i: ApibayItem): TorrentOption? {
        val hash = i.infoHash?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        val name = i.name.orEmpty()
        return TorrentOption(
            infoHash = hash,
            fileIdx = null,
            quality = TorrentParser.qualityOf(name),
            sizeBytes = i.size?.toLongOrNull()?.takeIf { it > 0 },
            seeders = i.seeders?.toIntOrNull() ?: 0,
            label = name,
            source = "apibay",
            trackers = emptyList(),
            addonBaseUrl = APIBAY_BASE_URL
        )
    }
}

class ApibayScraper(
    private val api: ApibayApi = NetworkClient.apibayApi,
    private val baseUrl: String = APIBAY_BASE_URL
) : TorrentScraper {
    override val id = "apibay"
    override val supportsMovies = true
    override val supportsTv = true

    override suspend fun search(query: MediaQuery): List<TorrentOption> {
        if (query.isTv) {
            val tag = "S%02dE%02d".format(query.season, query.episode)
            val searchTitle = ScraperText.stripYear(query.title)
            return ApibayParser.parse(fetch("$searchTitle $tag", videoOnly = true), query)
        }
        // IMDb lookup first; the index often has no match for an id, so fall back to title + year.
        val byId = ApibayParser.parse(fetch(query.imdbId, videoOnly = false), query)
        if (byId.isNotEmpty()) return byId
        val text = listOfNotNull(query.title, query.year?.toString()).joinToString(" ")
        return ApibayParser.parse(fetch(text, videoOnly = true), query)
    }

    private suspend fun fetch(q: String, videoOnly: Boolean): List<ApibayItem> {
        val enc = URLEncoder.encode(q, "UTF-8")
        val url = "${baseUrl.trimEnd('/')}/q.php?q=$enc" + if (videoOnly) "&cat=200" else ""
        return api.search(url)
    }
}
