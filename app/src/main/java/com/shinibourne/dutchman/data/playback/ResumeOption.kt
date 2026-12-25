package com.shinibourne.dutchman.data.playback

import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.torrent.EpisodeTarget

/** Asks a detail screen to open its sources sheet for a title/episode (the Resume fallback). */
data class SourcesRequest(val season: Int?, val episode: Int?, val nonce: Long = System.nanoTime())

object ResumeOption {
    /**
     * The torrent that was playing, rebuilt from [entry]. Null when the entry has no infoHash.
     * Size, runtime and trackers aren't stored: [TorrentOption.sizeBytes] and [TorrentOption.runtimeSeconds] stay
     * unknown (StreamPlan.bytesPerSec falls back to its default) and the engine finds peers through DHT.
     * [target] only matters to the engine when [ResumeEntry.fileIdx] is null.
     */
    fun from(
        entry: ResumeEntry,
        label: String,
        season: Int? = null,
        episode: Int? = null,
        anilistId: Int? = null
    ): TorrentOption? {
        if (entry.infoHash.isBlank()) return null
        val target = when {
            episode == null -> null
            anilistId != null -> EpisodeTarget(episode)
            season != null -> EpisodeTarget(episode, season, isTv = true)
            else -> null
        }
        return TorrentOption(
            infoHash = entry.infoHash,
            fileIdx = entry.fileIdx,
            quality = "",
            sizeBytes = null,
            seeders = 0,
            label = label,
            source = null,
            trackers = emptyList(),
            addonBaseUrl = "",
            runtimeSeconds = null,
            target = target
        )
    }
}

object AnimeResume {
    /** Resume entries of [anilistId] worth offering, by episode (null = a movie). */
    fun episodes(anilistId: Int, entries: Map<String, ResumeEntry>): Map<Int?, ResumeEntry> =
        entries.mapNotNull { (key, entry) ->
            if (!ResumePolicy.shouldOffer(entry)) return@mapNotNull null
            val parts = key.split(':')
            if (parts.size !in 2..3 || parts[0] != "anilist" || parts[1] != anilistId.toString()) {
                return@mapNotNull null
            }
            val episode = if (parts.size == 3) parts[2].toIntOrNull() ?: return@mapNotNull null else null
            episode to entry
        }.toMap()

    /** The furthest unfinished episode of [anilistId] worth offering (null episode = a movie). */
    fun latest(anilistId: Int, entries: Map<String, ResumeEntry>): Pair<Int?, ResumeEntry>? =
        episodes(anilistId, entries).entries.maxByOrNull { it.key ?: 0 }?.let { it.key to it.value }
}
