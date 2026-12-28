package com.shinibourne.dutchman.data.addon

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import com.shinibourne.dutchman.data.torrent.EpisodeTarget

@JsonClass(generateAdapter = true)
data class AddonStreamResponse(
    @Json(name = "streams") val streams: List<AddonStream> = emptyList()
)

@JsonClass(generateAdapter = true)
data class AddonStream(
    @Json(name = "name") val name: String? = null,
    @Json(name = "title") val title: String? = null,
    @Json(name = "infoHash") val infoHash: String? = null,
    @Json(name = "fileIdx") val fileIdx: Int? = null,
    @Json(name = "behaviorHints") val behaviorHints: AddonBehaviorHints? = null,
    @Json(name = "sources") val sources: List<String>? = null
)

@JsonClass(generateAdapter = true)
data class AddonBehaviorHints(
    @Json(name = "bingeGroup") val bingeGroup: String? = null,
    @Json(name = "filename") val filename: String? = null
)

data class TorrentOption(
    val infoHash: String,
    val fileIdx: Int?,
    val quality: String,
    val sizeBytes: Long?,
    val seeders: Int,
    val label: String,
    val source: String?,
    val trackers: List<String>,
    val addonBaseUrl: String,
    val videoCodec: VideoCodec = VideoCodec.UNKNOWN,
    val isHdr: Boolean = false,
    val is10Bit: Boolean = false,
    /** Runtime from TMDB, used to estimate the stream bitrate. */
    val runtimeSeconds: Int? = null,
    /** TV episodes: the episode to pick out of a multi-file torrent. */
    val target: EpisodeTarget? = null,
    /** Anime only: "Dual audio", "Batch", release group. */
    val extraChips: List<String> = emptyList(),
    /** Site that listed it, when [source] names something else (Torrentio reports the indexer there). */
    val site: String? = null,
    /** One file of a multi-file torrent. Only kept set for TV episodes, where single releases are preferred. */
    val isPack: Boolean = false,
    /** Dubbed or subtitled only for another market (see [LanguageHints]); listed after the others. */
    val foreignOnly: Boolean = false
)
