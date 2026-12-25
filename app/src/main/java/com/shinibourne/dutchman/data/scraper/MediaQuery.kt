package com.shinibourne.dutchman.data.scraper

/** What to look for. [season] and [episode] are both set for TV, both null for movies. */
data class MediaQuery(
    val imdbId: String,
    val title: String,
    val year: Int? = null,
    val season: Int? = null,
    val episode: Int? = null
) {
    val isTv: Boolean get() = season != null && episode != null
}
