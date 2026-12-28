package com.shinibourne.dutchman.presentation.state

import java.util.Locale

/** Text for the details meta row, episode rows and rating badges. */
object DetailsMeta {
    /** "★ 8.4"; null when TMDB has no votes. */
    fun rating(value: Double?): String? =
        value?.takeIf { it > 0 }?.let { String.format(Locale.ROOT, "★ %.1f", it) }

    /** The year of a "yyyy-MM-dd" date. */
    fun year(date: String?): String? =
        date?.take(4)?.takeIf { it.length == 4 && it.all(Char::isDigit) }

    /** "1h 52m", "48m" or "2h". */
    fun runtime(minutes: Int?): String? {
        if (minutes == null || minutes <= 0) return null
        val h = minutes / 60
        val m = minutes % 60
        return when {
            h == 0 -> "${m}m"
            m == 0 -> "${h}h"
            else -> "${h}h ${m}m"
        }
    }

    fun seasons(count: Int): String? = when {
        count <= 0 -> null
        count == 1 -> "1 season"
        else -> "$count seasons"
    }

    /** Everything after the rating: year, runtime or season count, first genre. */
    fun line(date: String?, length: String?, genre: String?): String =
        listOfNotNull(year(date), length, genre).joinToString(" · ")
}
