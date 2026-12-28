package com.shinibourne.dutchman.presentation.state

import com.shinibourne.dutchman.data.model.TmdbEpisodeDto

/** How episode lists are cut up and labelled. Dates are "yyyy-MM-dd", so they compare as text. */
object EpisodeList {
    const val PER_PAGE = 50
    const val GRID_COLUMNS = 5

    /** On wide screens; a part of [PER_PAGE] still ends in a full row. */
    const val GRID_COLUMNS_WIDE = 10
    private const val GRID_FROM = 13

    sealed interface Upcoming {
        data class On(val date: String) : Upcoming
        data object NoDate : Upcoming
    }

    /** The episode's own name; null when it only repeats the number ("Episode 4"). */
    fun name(number: Int, name: String?): String? =
        name?.trim()?.takeIf { it.isNotEmpty() && !it.equals("Episode $number", ignoreCase = true) }

    /**
     * Whether [episode] is still to come. TMDB often lists a coming season before it has dates; only in the
     * [newest] season is an episode nothing is known about taken for one of those, as old shows have gaps too.
     */
    fun upcoming(episode: TmdbEpisodeDto, newest: Boolean, today: String): Upcoming? {
        val date = episode.airDate?.takeIf { it.isNotBlank() }
        if (date != null) return if (date > today) Upcoming.On(date) else null
        val unknown = episode.stillPath == null && (episode.runtime ?: 0) <= 0 &&
            episode.overview.isNullOrBlank() && name(episode.episodeNumber, episode.name) == null
        return if (newest && unknown) Upcoming.NoDate else null
    }

    /** Numbers in a grid instead of rows: for a long list where most episodes have no picture or name to show. */
    fun asGrid(episodes: List<Int>, known: Set<Int>): Boolean =
        episodes.size >= GRID_FROM && episodes.count { it in known } * 2 < episodes.size
}
