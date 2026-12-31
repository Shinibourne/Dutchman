package com.shinibourne.dutchman.data.playback

import com.shinibourne.dutchman.data.library.LibraryKind
import com.shinibourne.dutchman.data.torrent.StreamPlan
import com.shinibourne.dutchman.data.torrent.TorrentEngine
import java.util.Locale

/**
 * What is being played. [key] is the resume-store key: `tmdbId` for a movie, `tmdbId:season:episode` for an episode.
 * [infoHash] and [fileIdx] identify the torrent source that was playing.
 */
data class PlaybackItem(
    val tmdbId: Int,
    val season: Int?,
    val episode: Int?,
    val infoHash: String,
    val fileIdx: Int?,
    /** Shown in the player's top bar. */
    val title: String? = null,
    /** False when the device lacks a decoder for this source, so the player starts with LibVLC. */
    val exoCanPlay: Boolean = true,
    /** File size / runtime of the chosen source; the slow-source check compares the download rate against it. */
    val estimatedBytesPerSec: Long = StreamPlan.DEFAULT_BYTES_PER_SEC,
    /** Set for anime; [tmdbId] is then unused and [episode] is the AniList episode (null for a movie). */
    val anilistId: Int? = null,
    /** Live-action Asian title: original audio and English subtitles by default. */
    val asian: Boolean = false,
    /** TMDB `original_language`, used when [asian]. */
    val originalLanguage: String? = null,
    /** Title and poster of the detail screen that started playback; the library lists show them. */
    val libraryTitle: String? = null,
    val posterUrl: String? = null,
    /** What the detail screen knew about the title's episodes; null when unknown (and for movies). */
    val guide: EpisodeGuide? = null,
    /** The source is one file of a multi-file torrent, so it may hold the next episode too. */
    val isPack: Boolean = false,
    /** Name of this episode when the detail screen knew it; shown on the player's second title line. */
    val episodeTitle: String? = null,
    /** Release year of a movie; shown on the player's second title line. */
    val releaseYear: Int? = null,
    /** Backdrop of the detail screen that started playback; the cast remote shows it. */
    val backdropUrl: String? = null
) {
    /** The episode after this one; null for the final episode, a movie, or when [guide] is unknown. */
    val nextEpisode: NextEpisode?
        get() = guide?.after(season, episode)

    /** Which library list entry this playback belongs to. */
    val libraryKind: LibraryKind
        get() = when {
            anilistId != null -> LibraryKind.ANIME
            season != null && episode != null -> LibraryKind.TV
            else -> LibraryKind.MOVIE
        }

    val libraryId: Int
        get() = anilistId ?: tmdbId

    val key: String
        get() = if (anilistId != null) {
            listOfNotNull("anilist", anilistId, episode).joinToString(":")
        } else if (season != null && episode != null) "$tmdbId:$season:$episode" else tmdbId.toString()
}

/** Where [item] was left. The file is the one that plays: a pack's source doesn't always say which that is. */
fun resumeEntry(item: PlaybackItem, positionMs: Long, durationMs: Long): ResumeEntry =
    ResumeEntry(positionMs, durationMs, item.infoHash, item.fileIdx ?: TorrentEngine.playing(item.infoHash)?.index)

data class ResumeEntry(
    val positionMs: Long,
    /** Total duration in ms, or -1 when the player didn't know it. */
    val durationMs: Long,
    val infoHash: String,
    val fileIdx: Int?
) {
    fun encode(): String = "$positionMs;$durationMs;$infoHash;${fileIdx ?: -1}"

    companion object {
        fun decode(raw: String): ResumeEntry? {
            val parts = raw.split(';')
            if (parts.size != 4) return null
            val position = parts[0].toLongOrNull() ?: return null
            val duration = parts[1].toLongOrNull() ?: return null
            val fileIdx = parts[3].toIntOrNull() ?: return null
            if (position < 0) return null
            return ResumeEntry(position, duration, parts[2], fileIdx.takeIf { it >= 0 })
        }
    }
}

object ResumePolicy {
    /** Past this fraction of the duration the item counts as watched and its resume entry is cleared. */
    private const val WATCHED_PERCENT = 95

    /** Positions before this aren't worth resuming. */
    const val MIN_RESUME_MS = 10_000L

    enum class Decision { SAVE, CLEAR, SKIP }

    fun evaluate(positionMs: Long, durationMs: Long): Decision = when {
        positionMs < 0 -> Decision.SKIP
        durationMs > 0 && positionMs * 100 > durationMs * WATCHED_PERCENT -> Decision.CLEAR
        positionMs < MIN_RESUME_MS -> Decision.SKIP
        else -> Decision.SAVE
    }

    fun shouldOffer(entry: ResumeEntry): Boolean = evaluate(entry.positionMs, entry.durationMs) == Decision.SAVE

    /** mm:ss, or h:mm:ss from one hour up. */
    fun formatPosition(positionMs: Long): String {
        val totalSeconds = (positionMs / 1000).coerceAtLeast(0)
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.ROOT, "%02d:%02d", minutes, seconds)
        }
    }
}
