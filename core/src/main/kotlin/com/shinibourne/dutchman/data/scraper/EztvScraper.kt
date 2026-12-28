package com.shinibourne.dutchman.data.scraper

import com.shinibourne.dutchman.data.logs.AppLog
import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.addon.TorrentParser
import com.shinibourne.dutchman.data.api.NetworkClient
import java.net.URLDecoder
import kotlinx.coroutines.withTimeoutOrNull

object EztvParser {
    /** Keeps only rows for [query]'s season and episode. */
    fun parse(items: List<EztvItem>, query: MediaQuery): List<TorrentOption> =
        items.filter {
            it.season?.toIntOrNull() == query.season && it.episode?.toIntOrNull() == query.episode
        }.mapNotNull(::toOption)

    private fun toOption(i: EztvItem): TorrentOption? {
        val hash = i.hash?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        val label = i.filename ?: i.title.orEmpty()
        return TorrentOption(
            infoHash = hash,
            fileIdx = null,
            quality = TorrentParser.qualityOf(label.ifBlank { i.title.orEmpty() }),
            sizeBytes = i.sizeBytes?.toLongOrNull()?.takeIf { it > 0 },
            seeders = i.seeds ?: 0,
            label = label,
            source = "EZTV",
            trackers = trackersOf(i.magnetUrl),
            addonBaseUrl = EZTV_BASE_URL
        )
    }

    private fun trackersOf(magnet: String?): List<String> =
        magnet.orEmpty().substringAfter('?', "").split('&')
            .filter { it.startsWith("tr=") }
            .map { URLDecoder.decode(it.removePrefix("tr="), "UTF-8") }
}

class EztvScraper(
    private val api: EztvApi = NetworkClient.eztvApi,
    private val baseUrl: String = EZTV_BASE_URL,
    /** Kept below the repository's per-source timeout so a slow deep crawl returns partial results. */
    private val deadlineMs: Long = DEADLINE_MS
) : TorrentScraper {
    override val id = "eztv"
    override val supportsMovies = false
    override val supportsTv = true

    override suspend fun search(query: MediaQuery): List<TorrentOption> {
        if (!query.isTv) return emptyList()
        val digits = query.imdbId.removePrefix("tt")
        val all = mutableListOf<EztvItem>()
        var fetched = 0
        var totalCount = 0
        var stop = "deadline"
        // withTimeoutOrNull: on timeout keep whatever pages were collected instead of failing.
        withTimeoutOrNull(deadlineMs) {
            for (page in 1..MAX_PAGES) {
                val url = "${baseUrl.trimEnd('/')}/api/get-torrents?imdb_id=$digits&limit=$PAGE_SIZE&page=$page"
                val resp = api.getTorrents(url)
                fetched++
                totalCount = resp.torrentsCount
                all += resp.torrents
                val reason = when {
                    resp.torrents.isEmpty() -> "empty"
                    all.size >= resp.torrentsCount -> "all"
                    pastTarget(resp.torrents, query) -> "pastTarget"
                    foundAndNothingNewer(all, resp.torrents, query) -> "found"
                    page == 1 && farBehind(resp.torrents, query) -> "farBehind"
                    page == MAX_PAGES -> "maxPages"
                    else -> null
                }
                if (reason != null) {
                    stop = reason
                    break
                }
            }
        }
        AppLog.d("TvSources", "eztv pages=$fetched fetched=${all.size} totalCount=$totalCount stop=$stop")
        return EztvParser.parse(all, query)
    }

    /** Newest-first paging: every row on the page is from an earlier season than the target. */
    private fun pastTarget(page: List<EztvItem>, q: MediaQuery): Boolean {
        val seasons = page.map { it.season?.toIntOrNull() }
        return seasons.isNotEmpty() && seasons.all { it != null && it < q.season!! }
    }

    /** Page 1 starts more than [MAX_SEASON_GAP] seasons above the target: EZTV rarely carries old seasons, so don't crawl. */
    private fun farBehind(page: List<EztvItem>, q: MediaQuery): Boolean {
        val lowest = page.mapNotNull { it.season?.toIntOrNull() }.minOrNull() ?: return false
        return lowest > q.season!! + MAX_SEASON_GAP
    }

    /**
     * The target episode is already collected and the page either has nothing newer than it or already reaches
     * older seasons (newest-first feed, so nothing further down can be newer).
     */
    private fun foundAndNothingNewer(all: List<EztvItem>, page: List<EztvItem>, q: MediaQuery): Boolean {
        val s = q.season!!
        val e = q.episode!!
        if (all.none { it.season?.toIntOrNull() == s && it.episode?.toIntOrNull() == e }) return false
        if (page.any { (it.season?.toIntOrNull() ?: s) < s }) return true
        return page.none {
            val ps = it.season?.toIntOrNull() ?: return@none false
            val pe = it.episode?.toIntOrNull() ?: 0
            ps > s || (ps == s && pe > e)
        }
    }

    private companion object {
        const val PAGE_SIZE = 100
        const val MAX_PAGES = 20
        const val DEADLINE_MS = 3_000L
        const val MAX_SEASON_GAP = 3
    }
}
