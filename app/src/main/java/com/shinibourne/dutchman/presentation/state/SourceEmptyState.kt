package com.shinibourne.dutchman.presentation.state

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** What to say when a source search ends with nothing to list. Dates are "yyyy-MM-dd" (java.time needs API 26). */
enum class SourceEmptyState(val message: String, val canRetry: Boolean) {
    NOT_RELEASED("Not released yet — no sources available.", false),
    IN_CINEMAS(
        "Recently released — likely still only in cinemas. Sources usually appear after the digital/Blu-ray release.",
        false
    ),
    NO_SOURCES("No sources found.", true),
    UNREACHABLE("Couldn't reach sources", true);

    companion object {
        private const val CINEMA_DAYS = 120L

        /**
         * [status] is the AniList status (null for TMDB), [format] "MOVIE" for movies, [releaseDate] the release or
         * air date when known.
         */
        fun of(
            status: String?,
            format: String?,
            releaseDate: String?,
            today: String,
            allFailed: Boolean
        ): SourceEmptyState {
            if (allFailed) return UNREACHABLE
            val now = epochDay(today)
            val released = releaseDate?.let(::epochDay)
            if (status == "NOT_YET_RELEASED" || (now != null && released != null && released > now)) return NOT_RELEASED
            if (format == "MOVIE" && now != null && released != null && now - released < CINEMA_DAYS) return IN_CINEMAS
            return NO_SOURCES
        }

        fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())

        private fun epochDay(date: String): Long? {
            val format = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply {
                timeZone = TimeZone.getTimeZone("UTC")
                isLenient = false
            }
            return runCatching { format.parse(date) }.getOrNull()?.let { it.time / 86_400_000L }
        }
    }
}
