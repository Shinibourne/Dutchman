package com.shinibourne.dutchman.presentation.state

import com.shinibourne.dutchman.data.anime.AnimeMedia
import com.shinibourne.dutchman.data.anime.AnimeStreamingEpisode
import com.shinibourne.dutchman.data.library.HistoryEntry
import com.shinibourne.dutchman.data.playback.ResumeEntry
import com.shinibourne.dutchman.data.playback.ResumePolicy

/** What the anime page's primary button does. A null episode is a movie. */
sealed class AnimeAction {
    abstract val label: String

    /** The episode the list highlights and opens on. */
    open val currentEpisode: Int? get() = null

    data class UpNext(val episode: Int) : AnimeAction() {
        override val label get() = "Play Episode $episode"
        override val currentEpisode get() = episode
    }

    data class Resume(val episode: Int?, val entry: ResumeEntry) : AnimeAction() {
        override val label: String
            get() {
                val at = ResumePolicy.formatPosition(entry.positionMs)
                return if (episode != null) "Resume Episode $episode · $at" else "Resume $at"
            }
        override val currentEpisode get() = episode
    }

    data class Start(val episode: Int?) : AnimeAction() {
        override val label get() = if (episode != null) "Play Episode $episode" else "Play"
    }

    object NotAired : AnimeAction() {
        override val label = "Not yet aired"
    }
}

data class AnimeEpisodeInfo(val title: String?, val thumbnail: String)

object AnimeDetails {
    const val EPISODES_PER_PAGE = EpisodeList.PER_PAGE

    /** Up next, else the furthest unfinished episode, else the first; [history] is this title's entry. */
    fun action(anime: AnimeMedia, history: HistoryEntry?, resumes: Map<Int?, ResumeEntry>): AnimeAction {
        val upNext = history?.takeIf { it.upNext }?.episode
        if (upNext != null) return AnimeAction.UpNext(upNext)
        val resume = resumes.entries.maxByOrNull { it.key ?: 0 }
        if (resume != null) return AnimeAction.Resume(resume.key, resume.value)
        if (anime.status == "NOT_YET_RELEASED" && anime.episodeCount == 0) return AnimeAction.NotAired
        return AnimeAction.Start(if (anime.isMovie) null else 1)
    }

    /** Everything after the rating: year, episode count, format, first genre. */
    fun meta(anime: AnimeMedia): String = listOfNotNull(
        DetailsMeta.year(anime.startDate),
        anime.episodes?.takeIf { it > 0 && !anime.isMovie }?.let { if (it == 1) "1 ep" else "$it eps" },
        format(anime.format),
        anime.genres.firstOrNull()
    ).joinToString(" · ")

    private fun format(format: String?): String? = when (format) {
        null -> null
        "MOVIE" -> "Movie"
        "TV_SHORT" -> "TV Short"
        "SPECIAL" -> "Special"
        "MUSIC" -> "Music"
        else -> format
    }

    fun sheetSubtitle(anime: AnimeMedia, episode: Int?): String =
        listOfNotNull(anime.title, episode?.let { "Episode $it" } ?: DetailsMeta.year(anime.startDate))
            .joinToString(" · ")

    /** 1..50, 51..100, … up to [count]. */
    fun ranges(count: Int): List<IntRange> =
        (1..count step EPISODES_PER_PAGE).map { it..minOf(count, it + EPISODES_PER_PAGE - 1) }

    /** Index in [ranges] of the range holding [episode]; 0 when there is none. */
    fun pageOf(episode: Int?, count: Int): Int =
        if (episode == null || episode !in 1..count) 0 else (episode - 1) / EPISODES_PER_PAGE

    /**
     * The one episode the history shows as finished: the one before "up next", or the stored one. ResumeStore
     * drops finished episodes, so nothing is known about older ones. "Up next" passes over [skipped] episodes.
     */
    fun watchedEpisode(history: HistoryEntry?, skipped: Set<Int> = emptySet()): Int? {
        val episode = history?.episode ?: return null
        return when {
            history.upNext -> (episode - 1 downTo 1).firstOrNull { it !in skipped }
            history.episodeFinished -> episode
            else -> null
        }
    }

    private val NUMBERED = Regex("(?i)^\\s*Episode\\s+(\\d+)(?![.\\d])\\s*[-–—:]?\\s*(.*)$")

    /**
     * Streaming entries by the number in their title; AniList lists them in no reliable order, so ones without
     * a number are dropped rather than guessed.
     */
    fun streamingByNumber(episodes: List<AnimeStreamingEpisode>): Map<Int, AnimeEpisodeInfo> =
        episodes.mapNotNull { episode ->
            val match = NUMBERED.find(episode.title) ?: return@mapNotNull null
            val number = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
            number to AnimeEpisodeInfo(match.groupValues[2].trim().ifEmpty { null }, episode.thumbnail)
        }.toMap()
}
