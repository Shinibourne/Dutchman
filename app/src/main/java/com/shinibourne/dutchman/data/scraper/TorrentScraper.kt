package com.shinibourne.dutchman.data.scraper

import com.shinibourne.dutchman.data.addon.TorrentOption

/**
 * A public-JSON-API torrent source. Implementations must throw on any failure
 * (network error, HTTP error, non-JSON body such as a challenge page); the caller
 * isolates failures per scraper. Do not add challenge/anti-bot workarounds.
 */
interface TorrentScraper {
    val id: String
    val supportsMovies: Boolean
    val supportsTv: Boolean

    suspend fun search(query: MediaQuery): List<TorrentOption>
}
