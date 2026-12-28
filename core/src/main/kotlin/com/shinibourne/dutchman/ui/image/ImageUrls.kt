package com.shinibourne.dutchman.ui.image

/** TMDB image URL builders. Pure JVM. Sizes: https://developer.themoviedb.org/docs/image-basics */
object ImageUrls {
    private const val ROOT = "https://image.tmdb.org/t/p/"

    /** Poster tiles are 108dp wide, 144dp on big screens, so w342 is plenty. */
    const val POSTER_TILE = ROOT + "w342"
    const val BACKDROP = ROOT + "w780"
    const val BACKDROP_WIDE = ROOT + "w1280"
    const val STILL = ROOT + "w300"

    /** Cast photos are 64dp circles. */
    const val PROFILE = ROOT + "w185"

    /** The detail hero uses [BACKDROP_WIDE] only on screens wider than this. */
    const val WIDE_SCREEN_DP = 800

    fun tmdbPoster(path: String?): String? = path?.takeIf { it.isNotBlank() }?.let { POSTER_TILE + it }

    fun tmdbProfile(path: String?): String? = path?.takeIf { it.isNotBlank() }?.let { PROFILE + it }

    fun tmdbBackdrop(path: String?, screenWidthDp: Int): String? {
        val base = if (screenWidthDp > WIDE_SCREEN_DP) BACKDROP_WIDE else BACKDROP
        return path?.takeIf { it.isNotBlank() }?.let { base + it }
    }

    /** The sharper version of a [BACKDROP] address; any other address as it is. */
    fun wider(url: String?): String? =
        if (url != null && url.startsWith(BACKDROP)) BACKDROP_WIDE + url.removePrefix(BACKDROP) else url
}
