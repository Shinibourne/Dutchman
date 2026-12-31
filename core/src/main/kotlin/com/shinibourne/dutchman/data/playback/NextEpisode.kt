package com.shinibourne.dutchman.data.playback

import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.anime.AnimeNameParser
import com.shinibourne.dutchman.data.torrent.EpisodeTarget
import com.shinibourne.dutchman.data.torrent.FileSelector
import com.shinibourne.dutchman.data.torrent.PlayingTorrent
import com.shinibourne.dutchman.data.torrent.SelectedVia
import com.shinibourne.dutchman.data.torrent.TorrentFileEntry

/** The episode that follows another. [season] is set for TV and null for anime, which numbers episodes straight through. */
data class NextEpisode(val season: Int?, val episode: Int) {
    /** "S1 · E6" for TV, "E13" for anime. */
    val label: String
        get() = if (season != null) "S$season · E$episode" else "E$episode"

    /** What the engine needs to pick this episode out of a multi-file torrent. */
    val target: EpisodeTarget
        get() = if (season != null) EpisodeTarget(episode, season, isTv = true) else EpisodeTarget(episode)
}

/** One TMDB season; [episodes] <= 0 means the count is unknown or the season has nothing listed yet. */
data class SeasonSize(val season: Int, val episodes: Int)

object NextEpisodes {
    /**
     * TV: season [season], episode [episode] is followed by E+1 of the same season, and after the season's last episode
     * by E1 of the next season that has episodes. Season 0 (specials) is neither a starting point nor a destination.
     * None after the final episode. A season whose episode count is unknown allows E+1, since that is all we can tell.
     */
    fun tv(season: Int, episode: Int, seasons: List<SeasonSize>): NextEpisode? {
        if (season <= 0 || episode <= 0) return null
        val regular = seasons.filter { it.season > 0 }
        val count = regular.firstOrNull { it.season == season }?.episodes?.takeIf { it > 0 }
        if (count == null || episode < count) return NextEpisode(season, episode + 1)
        val following = regular.filter { it.season > season && it.episodes > 0 }.minByOrNull { it.season }
        return following?.let { NextEpisode(it.season, 1) }
    }

    /**
     * Anime: the first after E that is not in [skip], up to [count], the AniList episode count. A null or zero count
     * (unknown) allows any.
     */
    fun anime(episode: Int, count: Int?, skip: Set<Int> = emptySet()): NextEpisode? {
        if (episode <= 0) return null
        val next = generateSequence(episode + 1) { it + 1 }.first { it !in skip }
        if (count != null && count > 0 && next > count) return null
        return NextEpisode(null, next)
    }
}

/** What a title's detail screen knew about its episodes when playback started; enough to say what comes next. */
sealed interface EpisodeGuide {
    /** The episode after [season]/[episode]; null after the final one, or when either number is missing. */
    fun after(season: Int?, episode: Int?): NextEpisode?

    /** The name of [season]/[episode] when the detail screen had it; null when unknown. */
    fun episodeTitle(season: Int?, episode: Int?): String?

    /** [titles] maps (season, episode) to the TMDB episode name, for the seasons the detail screen had loaded. */
    data class Tv(
        val seasons: List<SeasonSize>,
        val titles: Map<Pair<Int, Int>, String> = emptyMap()
    ) : EpisodeGuide {
        override fun after(season: Int?, episode: Int?): NextEpisode? =
            if (season == null || episode == null) null else NextEpisodes.tv(season, episode, seasons)

        override fun episodeTitle(season: Int?, episode: Int?): String? =
            if (season == null || episode == null) null else titles[season to episode]
    }

    /** [titles] maps the episode number to its AniList streaming-episode name; [skip] is the filler nobody wants. */
    data class Anime(
        val episodeCount: Int?,
        val titles: Map<Int, String> = emptyMap(),
        val skip: Set<Int> = emptySet()
    ) : EpisodeGuide {
        override fun after(season: Int?, episode: Int?): NextEpisode? =
            if (episode == null) null else NextEpisodes.anime(episode, episodeCount, skip)

        override fun episodeTitle(season: Int?, episode: Int?): String? =
            if (episode == null) null else titles[episode]
    }
}

object PackEpisodes {
    /**
     * Whether the torrent holding [files] has a file for [target] of its own. A single-file torrent, or one where the
     * parser finds no such episode, answers false: the selector would fall back to the largest file, which is the
     * episode already playing.
     */
    fun contains(files: List<TorrentFileEntry>, target: EpisodeTarget): Boolean {
        val selection = FileSelector.explain(files, null, target)
        return selection.index != null &&
            (selection.via == SelectedVia.TV_MATCH || selection.via == SelectedVia.ANIME_MATCH)
    }

    /**
     * [option], which is playing, for the [next] episode; null when its torrent doesn't have that. [torrent] says what
     * it holds. Without it the release name decides, which a resumed title no longer has.
     */
    fun next(option: TorrentOption, next: NextEpisode, torrent: PlayingTorrent?): TorrentOption? {
        val before = option.target
        val target = before?.copy(episode = next.episode, season = next.season ?: before.season) ?: next.target
        val same = option.copy(fileIdx = null, target = target, isPack = true)
        if (torrent == null) return same.takeIf { option.isPack }
        if (target.isTv) return same.takeIf { contains(torrent.files, target) }
        val file = torrent.files.firstOrNull { it.index == torrent.index }
            ?: return same.takeIf { contains(torrent.files, target) }
        following(torrent.files, file, before?.episode, next)?.let { return same.copy(fileIdx = it.index) }
        // A resumed anime doesn't know its season, and a pack can hold several: the file that plays does.
        val seasoned = target.copy(season = target.season ?: AnimeNameParser.parse(file.path).season)
        return same.copy(target = seasoned).takeIf { contains(torrent.files, seasoned) }
    }

    /**
     * The file that is as far after [file] as [next] is after [playing]: one, or more past filler. A file can count on
     * from the season before, so its own number is what is added to. Of the same folder, season and kind (an OVA is followed by an OVA).
     */
    private fun following(
        files: List<TorrentFileEntry>, file: TorrentFileEntry, playing: Int?, next: NextEpisode
    ): TorrentFileEntry? {
        val now = AnimeNameParser.parse(file.path)
        val episode = now.episodes?.takeIf { it.first == it.last }?.first ?: return null
        if (next.season != null && next.episode != episode + 1) return null
        val steps = if (next.season != null || playing == null) 1 else (next.episode - playing).coerceAtLeast(1)
        fun folder(path: String) = path.substringBeforeLast('/', "")
        return files
            .filter { FileSelector.isVideo(it.path) && !FileSelector.isPadFile(it.path) && folder(it.path) == folder(file.path) }
            .map { it to AnimeNameParser.parse(it.path) }
            .filter { (_, name) ->
                name.episodes?.first == episode + steps && name.season == now.season && name.isExtra == now.isExtra &&
                    name.title.equals(now.title, ignoreCase = true)
            }
            .maxByOrNull { it.first.size }?.first
    }
}

/** What the player's "Next" button knows between position updates. */
data class NextButtonState(
    val visible: Boolean = false,
    val lastPositionMs: Long = -1L,
    /** Set by a seek back inside the window; cleared once the position leaves the window. */
    val hiddenBySeek: Boolean = false
)

/** When an episode ends: count down, then start the next one by itself. */
object AutoplayPolicy {
    const val COUNTDOWN_SECONDS = 5

    /** Stopped this close to the end counts as finished: backends don't always report the end itself. */
    const val END_SLACK_MS = 2_000L

    /**
     * The episode is over: the backend said so, or playback stopped (not buffering) within [END_SLACK_MS] of the end.
     * LibVLC can follow its end event with a stop, and a seek to the very end may never produce one.
     */
    fun isEnded(endReported: Boolean, positionMs: Long, durationMs: Long, playing: Boolean, buffering: Boolean): Boolean =
        endReported || (durationMs > 0 && positionMs >= 0 && durationMs - positionMs <= END_SLACK_MS && !playing && !buffering)

    /**
     * True while the "Up next" countdown runs: the episode reached its end, there is a next one, the setting is on,
     * nothing else (an error, the resume prompt) owns the screen, and the viewer didn't cancel it.
     */
    fun shouldCountDown(
        ended: Boolean,
        hasNext: Boolean,
        autoplayOn: Boolean,
        blocked: Boolean,
        cancelled: Boolean
    ): Boolean = ended && hasNext && autoplayOn && !blocked && !cancelled
}

object NextButtonPolicy {
    /** Shown once this little time (or less) remains... */
    const val REMAINING_MS = 60_000L

    /** ...or from this fraction of the duration on. */
    const val WATCHED_PERCENT = 95

    /** A position this far behind the previous one is a seek back, not jitter. */
    const val SEEK_BACK_MS = 2_000L

    fun inWindow(positionMs: Long, durationMs: Long): Boolean =
        durationMs > 0 && positionMs >= 0 &&
            (durationMs - positionMs <= REMAINING_MS || positionMs * 100 >= durationMs * WATCHED_PERCENT)

    /** The state after a position/duration update. */
    fun update(state: NextButtonState, positionMs: Long, durationMs: Long): NextButtonState {
        val inWindow = inWindow(positionMs, durationMs)
        val soughtBack = state.lastPositionMs >= 0 && positionMs < state.lastPositionMs - SEEK_BACK_MS
        val hidden = when {
            !inWindow -> false
            soughtBack -> true
            else -> state.hiddenBySeek
        }
        return NextButtonState(visible = inWindow && !hidden, lastPositionMs = positionMs, hiddenBySeek = hidden)
    }
}
