package com.shinibourne.dutchman.data.scraper

/** Holds the scrapers and a per-source on/off toggle (all on by default). */
class ScraperRegistry(
    val scrapers: List<TorrentScraper> = defaultScrapers()
) {
    private val disabled = mutableSetOf<String>()

    fun isEnabled(id: String): Boolean = id !in disabled

    @Synchronized
    fun setEnabled(id: String, enabled: Boolean) {
        if (enabled) disabled.remove(id) else disabled.add(id)
    }

    /** Enabled scrapers that support the kind of [query]. */
    @Synchronized
    fun enabledFor(query: MediaQuery): List<TorrentScraper> =
        scrapers.filter {
            it.id !in disabled && (if (query.isTv) it.supportsTv else it.supportsMovies)
        }

    companion object {
        fun defaultScrapers(): List<TorrentScraper> = listOf(ApibayScraper(), EztvScraper())
    }
}
