package com.shinibourne.dutchman.data.addon

import com.shinibourne.dutchman.data.torrent.FileSelector
import com.shinibourne.dutchman.data.device.DeviceCodecCaps
import com.shinibourne.dutchman.data.settings.QualityPreference
import com.shinibourne.dutchman.data.torrent.ProbeResult

object TorrentParser {

    private val seedersRegex = Regex("""👤\s*(\d+)""")
    private val sizeRegex = Regex("""💾\s*([\d.,]+)\s*(TB|GB|MB|KB)""", RegexOption.IGNORE_CASE)
    private val sourceRegex = Regex("""⚙️?\s*([^\n]+)""")
    private val qualityRegex = Regex("""(2160p|4k|1080p|720p|480p)""", RegexOption.IGNORE_CASE)

    private val qualityRank = mapOf("2160p" to 4, "1080p" to 3, "720p" to 2, "480p" to 1)

    private val hevcRegex = Regex("""(?<![a-z0-9])(?:x\.?265|h\.?265|hevc)(?![a-z0-9])""", RegexOption.IGNORE_CASE)
    private val av1Regex = Regex("""(?<![a-z0-9])av1(?![a-z0-9])""", RegexOption.IGNORE_CASE)
    private val h264Regex = Regex("""(?<![a-z0-9])(?:x\.?264|h\.?264|avc)(?![a-z0-9])""", RegexOption.IGNORE_CASE)
    private val hdrRegex = Regex(
        """(?<![a-z0-9])(?:hdr10(?:\+|plus)?|hdr|dolby[ ._-]?vision|dovi|dv)(?![a-z0-9])""",
        RegexOption.IGNORE_CASE
    )
    private val tenBitRegex = Regex(
        """(?<![a-z0-9])(?:10[ ._-]?bits?|hi10p?|main[ ._-]?10)(?![a-z0-9])""",
        RegexOption.IGNORE_CASE
    )

    /** Codec, HDR and bit depth hinted by a release name or addon title. */
    fun detectTraits(text: String): MediaTraits {
        val codec = when {
            av1Regex.containsMatchIn(text) -> VideoCodec.AV1
            hevcRegex.containsMatchIn(text) -> VideoCodec.HEVC
            h264Regex.containsMatchIn(text) -> VideoCodec.H264
            else -> VideoCodec.UNKNOWN
        }
        return MediaTraits(codec, hdrRegex.containsMatchIn(text), tenBitRegex.containsMatchIn(text))
    }

    fun parse(stream: AddonStream, addonBaseUrl: String): TorrentOption? {
        val hash = stream.infoHash?.trim()?.lowercase()
        if (hash.isNullOrEmpty()) return null

        val name = stream.name.orEmpty()
        val title = stream.title.orEmpty()
        val text = "$name\n$title"

        val quality = qualityRegex.find(name)?.value?.let(::normalizeQuality)
            ?: qualityRegex.find(title)?.value?.let(::normalizeQuality)
            ?: "Unknown"

        val seeders = seedersRegex.find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val size = sizeRegex.find(text)?.let { toBytes(it.groupValues[1], it.groupValues[2]) }
        val source = sourceRegex.find(text)?.groupValues?.get(1)?.trim()

        val trackers = stream.sources.orEmpty()
            .filter { it.startsWith("tracker:") }
            .map { it.removePrefix("tracker:") }

        val label = (stream.behaviorHints?.filename ?: title.lineSequence().firstOrNull().orEmpty())
            .trim()
        val traits = detectTraits("$text\n${stream.behaviorHints?.filename.orEmpty()}")

        return TorrentOption(
            infoHash = hash,
            fileIdx = stream.fileIdx,
            quality = quality,
            sizeBytes = size,
            seeders = seeders,
            label = label,
            source = source,
            trackers = trackers,
            addonBaseUrl = addonBaseUrl,
            videoCodec = traits.videoCodec,
            isHdr = traits.isHdr,
            is10Bit = traits.is10Bit,
            site = "Torrentio",
            isPack = isPack(title),
            // The flags line ("🇷🇺 / 🇬🇧") is only in the stream text, not in the label.
            foreignOnly = LanguageHints.isForeignOnly(text)
        )
    }

    /** Torrentio puts the torrent name and then the file name above the stats line when the torrent is a pack. */
    private fun isPack(title: String): Boolean {
        val lines = title.lines()
        val stats = lines.indexOfFirst { seedersRegex.containsMatchIn(it) }
        return stats >= 0 && lines.take(stats).count { it.isNotBlank() } > 1
    }

    fun parseAll(response: AddonStreamResponse, addonBaseUrl: String): List<TorrentOption> =
        response.streams.mapNotNull { parse(it, addonBaseUrl) }

    /** Quality label (e.g. "1080p") found in [text], or "Unknown". */
    fun qualityOf(text: String): String =
        qualityRegex.find(text)?.value?.let(::normalizeQuality) ?: "Unknown"

    /**
     * Drop dead torrents and ones that aren't a video (their seeder counts are often faked), dedupe by infoHash+fileIdx, sort by quality then seeders.
     * Options from scrapers carry no traits, so they are filled in from the label here.
     */
    fun rank(options: List<TorrentOption>): List<TorrentOption> =
        options
            .filter { it.seeders > 0 && !FileSelector.isNeverVideo(it.label) }
            .distinctBy { it.infoHash to it.fileIdx }
            .map(::withDetectedTraits)
            .sortedWith(
                compareByDescending<TorrentOption> { qualityRank[it.quality] ?: 0 }
                    .thenByDescending { it.seeders }
            )

    /**
     * Device-aware order for the source list: options the device can decode first (by [preference]; unknown quality
     * last), then the rest in the same order. Within a quality, [isHighBitrate] options
     * come after the others. Right after playability, options with fewer than [WEAK_SEEDERS] seeders sink below every
     * healthier one, whatever their quality, and then releases only for another market ([TorrentOption.foreignOnly])
     * sink below the rest. Stable, so seeders order is kept. Packs are then moved down, see [demotePacks].
     */
    fun rankForDevice(
        options: List<TorrentOption>,
        caps: DeviceCodecCaps,
        preference: QualityPreference = QualityPreference.AUTO
    ): List<TorrentOption> =
        options
            .map(::withDetectedTraits)
            .sortedWith(
                compareByDescending<TorrentOption> { caps.canPlay(it) }
                    .thenBy { it.seeders < WEAK_SEEDERS }
                    .thenBy { it.foreignOnly }
                    .thenBy { preference.rank(it.quality) }
                    .thenBy { isHighBitrate(it) }
                    .thenByDescending { it.seeders }
            )
            .let { demotePacks(it, caps) }

    /** Below this many seeders a source is "weak" and ranks under every healthier one. */
    const val WEAK_SEEDERS = 5

    /** A single-episode release always outranks a pack of the same quality from this many seeders... */
    const val STRONG_SINGLE_SEEDERS = 15

    /** ...or, from this many seeders... */
    const val MIN_SINGLE_SEEDERS = 10

    /** ...when it also has at least this share of the pack's seeders. */
    private const val MIN_SINGLE_SHARE_PERCENT = 30

    /**
     * Moves each pack below the last healthy enough single-episode option of the same quality and playability.
     * Nothing is dropped, and a pack with no such rival keeps its place.
     */
    private fun demotePacks(ranked: List<TorrentOption>, caps: DeviceCodecCaps): List<TorrentOption> =
        ranked.mapIndexed { index, option ->
            var position = index * 2
            if (option.isPack) {
                val lastRival = ranked.indexOfLast {
                    !it.isPack && it.quality == option.quality && caps.canPlay(it) == caps.canPlay(option) &&
                        (it.seeders >= STRONG_SINGLE_SEEDERS ||
                            (it.seeders >= MIN_SINGLE_SEEDERS &&
                                it.seeders * 100L >= option.seeders.toLong() * MIN_SINGLE_SHARE_PERCENT))
                }
                if (lastRival > index) position = lastRival * 2 + 1
            }
            position to option
        }.sortedBy { it.first }.map { it.second }

    /** From this piece size a source is slow to start. */
    const val LARGE_PIECE_BYTES = 16 * 1024 * 1024

    /** Up to this piece size a source starts fast. */
    const val FAST_PIECE_BYTES = 8 * 1024 * 1024

    fun isDead(probe: ProbeResult): Boolean = probe.failed

    /**
     * Re-orders [ranked] (the [rankForDevice] order) with probe results. Playable options stay first; within each
     * playability group: healthy probed, then unprobed (order kept), then dead. Healthy probed options go by quality
     * preference, then piece size bucket, then metadata time; one with large pieces also sinks below every fast one,
     * whatever its quality. Peer counts are not used: the probe undercounts them.
     */
    fun rankWithProbes(
        ranked: List<TorrentOption>,
        probes: List<ProbeResult>,
        preference: QualityPreference = QualityPreference.AUTO,
        canPlay: (TorrentOption) -> Boolean
    ): List<TorrentOption> {
        val byKey = probes.associateBy { it.infoHash to it.fileIdx }
        fun probeOf(o: TorrentOption) = byKey[o.infoHash to o.fileIdx]
        val (playable, rest) = ranked.partition(canPlay)
        return listOf(playable, rest).flatMap { group ->
            val (probed, unprobed) = group.partition { probeOf(it) != null }
            val (dead, healthy) = probed.partition { isDead(probeOf(it)!!) }
            val ordered = healthy.sortedWith(
                compareBy<TorrentOption> { it.foreignOnly }
                    .thenBy { preference.rank(it.quality) }
                    .thenBy { pieceBucket(probeOf(it)!!) }
                    .thenBy { probeOf(it)!!.metadataMs }
            )
            demoteLargePieces(ordered) { probeOf(it)!! } + unprobed + dead
        }
    }

    /** 0 = fast start, 1 = in between, 2 = slow start. */
    private fun pieceBucket(probe: ProbeResult): Int = when {
        probe.pieceLengthBytes <= FAST_PIECE_BYTES -> 0
        probe.pieceLengthBytes < LARGE_PIECE_BYTES -> 1
        else -> 2
    }

    private fun demoteLargePieces(
        ordered: List<TorrentOption>,
        probeOf: (TorrentOption) -> ProbeResult
    ): List<TorrentOption> {
        val lastFast = ordered.indexOfLast { pieceBucket(probeOf(it)) == 0 }
        return ordered.mapIndexed { index, option ->
            val sinks = index < lastFast && pieceBucket(probeOf(option)) == 2
            (if (sinks) lastFast * 2 + 1 else index * 2) to option
        }.sortedBy { it.first }.map { it.second }
    }

    /** Above this estimated bitrate (800 KB/s) a source may not keep up with playback. */
    const val HIGH_BITRATE_BYTES_PER_SEC = 800L * 1024

    /** size / runtime above [HIGH_BITRATE_BYTES_PER_SEC]; false when either is unknown. */
    fun isHighBitrate(option: TorrentOption): Boolean {
        val size = option.sizeBytes ?: return false
        val runtime = option.runtimeSeconds?.takeIf { it > 0 } ?: return false
        return size / runtime > HIGH_BITRATE_BYTES_PER_SEC
    }

    private fun withDetectedTraits(o: TorrentOption): TorrentOption {
        val t = detectTraits(o.label)
        return o.copy(
            videoCodec = if (o.videoCodec != VideoCodec.UNKNOWN) o.videoCodec else t.videoCodec,
            isHdr = o.isHdr || t.isHdr,
            is10Bit = o.is10Bit || t.is10Bit,
            foreignOnly = o.foreignOnly || LanguageHints.isForeignOnly(o.label)
        )
    }

    private fun normalizeQuality(q: String): String =
        if (q.equals("4k", ignoreCase = true)) "2160p" else q.lowercase()

    private fun toBytes(value: String, unit: String): Long? {
        val v = value.replace(",", "").toDoubleOrNull() ?: return null
        val mult = when (unit.uppercase()) {
            "KB" -> 1024.0
            "MB" -> 1024.0 * 1024
            "GB" -> 1024.0 * 1024 * 1024
            "TB" -> 1024.0 * 1024 * 1024 * 1024
            else -> return null
        }
        return (v * mult).toLong()
    }
}
