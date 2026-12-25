package com.shinibourne.dutchman.presentation.state

import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.addon.TorrentParser
import com.shinibourne.dutchman.data.addon.VideoCodec
import com.shinibourne.dutchman.data.anime.AnimeOptions
import com.shinibourne.dutchman.data.device.DeviceCodecCaps
import com.shinibourne.dutchman.data.device.DeviceCodecSupport
import com.shinibourne.dutchman.data.settings.LiveSettings
import com.shinibourne.dutchman.data.settings.QualityPreference
import com.shinibourne.dutchman.data.torrent.ProbeResult
import com.shinibourne.dutchman.data.torrent.SourceProbe
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** One ready-to-draw row of the source list. Everything the UI needs is computed before it gets here. */
data class SourceItem(
    val option: TorrentOption,
    /** False when the device has no decoder for this source ("May not play on this device"). */
    val playable: Boolean,
    /** "1080p · 2.1 GB · 👤 120 · Nyaa" */
    val headline: String,
    /** "4K", "HEVC", "AV1", "HDR", "High bitrate — may buffer" */
    val chips: List<String>,
    /** Cached on the debrid service: plays without peers. */
    val cached: Boolean = false,
    /** The quality setting this list was ranked with; a later re-order uses the same one. */
    val preference: QualityPreference = QualityPreference.AUTO
)

object SourceItems {
    /** Rows shown before "Show all (N)". */
    const val PREVIEW_COUNT = 20
    const val HIGH_BITRATE_CHIP = "High bitrate — may buffer"
    const val PACK_CHIP = "Pack"
    const val NO_PEERS_CHIP = "No peers right now"
    const val FAST_START_CHIP = "Fast start"
    const val SLOW_START_CHIP = "Slow start"
    const val OTHER_LANGUAGE_CHIP = "Other language"

    /** Ranks [options] for the device and maps them to rows. CPU work: call off the main thread. */
    fun build(
        options: List<TorrentOption>,
        caps: DeviceCodecCaps,
        preference: QualityPreference = QualityPreference.AUTO
    ): List<SourceItem> {
        val ranked = TorrentParser.rankForDevice(options, caps, preference)
        if (ranked.any { it.target?.isTv == true }) logSummary(ranked)
        return ranked.map { option ->
            SourceItem(
                option = option,
                playable = caps.canPlay(option),
                headline = headlineFor(option),
                chips = chipsFor(option),
                preference = preference
            )
        }
    }

    /** The "TvSources" summary, in the order the user sees. Never logs URLs, hashes or trackers. */
    private fun logSummary(ranked: List<TorrentOption>) {
        val top = ranked.take(3).joinToString { "${it.quality}/${it.seeders}/${it.isPack}" }
        // android.util.Log is not available in local unit tests.
        runCatching {
            android.util.Log.i("TvSources", "total=${ranked.size} packs=${ranked.count { it.isPack }} top3=[$top]")
        }
    }

    /**
     * [items] as they should be shown for [state]: unchanged while checking or when the results belong to another
     * list; then labelled, and re-ordered if probing finished. The row at [pressedIndex] does not move.
     */
    fun withProbes(items: List<SourceItem>, state: ProbeState, pressedIndex: Int? = null): List<SourceItem> {
        if (state.checking || state.results.isEmpty() || state.items != items) return items
        val byKey = state.results.associateBy { it.infoHash to it.fileIdx }
        val labelled = items.map { item ->
            val probe = byKey[item.option.infoHash to item.option.fileIdx] ?: return@map item
            item.copy(chips = probeChips(probe) + item.chips)
        }
        if (!state.finished) return labelled
        val playable = items.filter { it.playable }.map { it.option }.toSet()
        val preference = items.firstOrNull()?.preference ?: QualityPreference.AUTO
        val order = TorrentParser.rankWithProbes(items.map { it.option }, state.results, preference) { it in playable }
        val rows = labelled.associateBy { it.option }
        return keepInPlace(order.map { rows.getValue(it) }, labelled, pressedIndex)
    }

    /**
     * Marks the rows whose (infoHash, fileIdx) is in [cached] and sorts them first within each playability group,
     * ahead of every other demotion; the order is otherwise kept. With a quality preference, the cached rows are also
     * ordered by it (after other-language releases); seeders don't matter for them. Peer-based start labels are dropped.
     */
    fun withDebrid(items: List<SourceItem>, cached: Set<Pair<String, Int?>>): List<SourceItem> {
        if (cached.isEmpty()) return items
        val peerChips = setOf(FAST_START_CHIP, SLOW_START_CHIP, NO_PEERS_CHIP)
        return items.map { item ->
            if (item.option.infoHash to item.option.fileIdx in cached) {
                item.copy(cached = true, chips = item.chips - peerChips)
            } else {
                item
            }
        }.sortedWith(
            compareByDescending<SourceItem> { it.playable }
                .thenByDescending { it.cached }
                .thenBy { it.cached && it.preference != QualityPreference.AUTO && it.option.foreignOnly }
                .thenBy {
                    if (it.cached && it.preference != QualityPreference.AUTO) it.preference.rank(it.option.quality) else 0
                }
        )
    }

    /** [reordered] with the row the finger is on (at [index] of [shown]) left where it is. */
    fun keepPressed(reordered: List<SourceItem>, shown: List<SourceItem>, index: Int?): List<SourceItem> {
        val pressed = index?.let { shown.getOrNull(it) } ?: return reordered
        val now = reordered.firstOrNull { it.option == pressed.option } ?: return reordered
        return reordered.toMutableList().apply {
            remove(now)
            add(minOf(index, size), now)
        }
    }

    private fun keepInPlace(reordered: List<SourceItem>, before: List<SourceItem>, index: Int?): List<SourceItem> {
        val pressed = index?.let { before.getOrNull(it) } ?: return reordered
        return reordered.toMutableList().apply {
            remove(pressed)
            add(index, pressed)
        }
    }

    internal fun probeChips(probe: ProbeResult): List<String> = when {
        TorrentParser.isDead(probe) -> listOf(NO_PEERS_CHIP)
        probe.pieceLengthBytes <= TorrentParser.FAST_PIECE_BYTES -> listOf(FAST_START_CHIP)
        probe.pieceLengthBytes >= TorrentParser.LARGE_PIECE_BYTES -> listOf(SLOW_START_CHIP)
        else -> emptyList()
    }

    /** The "reranked" log line for a finished [state]: quality/metadata ms/piece MB of the new top three. */
    internal fun rerankedSummary(state: ProbeState): String {
        val probes = state.results.associateBy { it.infoHash to it.fileIdx }
        val top = withProbes(state.items, state).take(3).joinToString {
            val p = probes[it.option.infoHash to it.option.fileIdx]?.takeIf { r -> !r.failed }
            val piece = p?.let { r -> SourceProbe.megabytes(r.pieceLengthBytes) } ?: "?"
            "${it.option.quality}/${p?.metadataMs ?: "?"}/$piece"
        }
        return "reranked top3=[$top]"
    }

    fun visible(items: List<SourceItem>, showAll: Boolean): List<SourceItem> =
        if (showAll || items.size <= PREVIEW_COUNT) items else items.subList(0, PREVIEW_COUNT)

    fun hasHidden(items: List<SourceItem>, showAll: Boolean): Boolean = !showAll && items.size > PREVIEW_COUNT

    internal fun headlineFor(option: TorrentOption): String = listOfNotNull(
        option.quality,
        formatSize(option.sizeBytes),
        "👤 ${option.seeders}",
        option.site ?: option.source
    ).joinToString(" · ")

    internal fun chipsFor(option: TorrentOption): List<String> = buildList {
        if (option.quality == "2160p") add("4K")
        when (option.videoCodec) {
            VideoCodec.HEVC -> add("HEVC")
            VideoCodec.AV1 -> add("AV1")
            else -> {}
        }
        if (option.isHdr) add("HDR")
        if (TorrentParser.isHighBitrate(option)) add(HIGH_BITRATE_CHIP)
        if (option.isPack && AnimeOptions.BATCH_CHIP !in option.extraChips) add(PACK_CHIP)
        if (option.foreignOnly) add(OTHER_LANGUAGE_CHIP)
        addAll(option.extraChips)
    }

    internal fun formatSize(bytes: Long?): String = when {
        bytes == null -> "?"
        bytes >= 1_073_741_824L -> "%.1f GB".format(bytes / 1_073_741_824.0)
        else -> "%d MB".format(bytes / 1_048_576L)
    }
}

/**
 * Ranking, codec-support probing ([DeviceCodecSupport] touches `MediaCodecList` the first time) and row mapping,
 * on [dispatcher] so none of it runs on the main thread.
 */
class SourceRanker(
    private val caps: () -> DeviceCodecCaps = { DeviceCodecSupport.caps },
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val preference: () -> QualityPreference = { LiveSettings.preferredQuality }
) {
    suspend fun rank(options: List<TorrentOption>): List<SourceItem> =
        withContext(dispatcher) { SourceItems.build(options, caps(), preference()) }
}
