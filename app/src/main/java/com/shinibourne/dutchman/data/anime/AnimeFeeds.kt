package com.shinibourne.dutchman.data.anime

import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.addon.TorrentParser
import org.w3c.dom.Element
import java.net.URLDecoder
import javax.xml.parsers.DocumentBuilderFactory

/** One row of a title-searched feed, before filtering. */
data class FeedItem(
    val title: String,
    val infoHash: String,
    val sizeBytes: Long?,
    val seeders: Int,
    val trackers: List<String> = emptyList(),
    val fileCount: Int? = null
)

object AnimeToshoParser {
    private val adapter = Moshi.Builder().build()
        .adapter<List<Any?>>(Types.newParameterizedType(List::class.java, Any::class.java))

    fun parse(json: String): List<FeedItem> = adapter.fromJson(json).orEmpty().mapNotNull { row ->
        val m = row as? Map<*, *> ?: return@mapNotNull null
        val hash = (m["info_hash"] as? String)?.trim()?.lowercase()?.takeIf { it.length == 40 }
            ?: return@mapNotNull null
        val title = m["title"] as? String ?: return@mapNotNull null
        val magnet = m["magnet_uri"] as? String
        FeedItem(
            title = title,
            infoHash = hash,
            sizeBytes = (m["total_size"] as? Number)?.toLong()?.takeIf { it > 0 },
            seeders = (m["seeders"] as? Number)?.toInt() ?: 0,
            trackers = magnet.orEmpty().substringAfter('?', "").split('&')
                .filter { it.startsWith("tr=") }
                .mapNotNull { runCatching { URLDecoder.decode(it.removePrefix("tr="), "UTF-8") }.getOrNull() },
            fileCount = (m["num_files"] as? Number)?.toInt()
        )
    }
}

object NyaaRssParser {
    private const val TRACKER = "http://nyaa.tracker.wf:7777/announce"

    fun parse(xml: String): List<FeedItem> {
        // A DTD has no place in this feed; rejecting it also rules out entity expansion.
        require("<!DOCTYPE" !in xml) { "Unexpected document type in RSS" }
        val document = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            .parse(xml.byteInputStream())
        require(document.documentElement.tagName == "rss") { "Not an RSS feed" }
        val items = document.getElementsByTagName("item")
        return (0 until items.length).mapNotNull { i ->
            val item = items.item(i) as Element
            fun text(tag: String) = item.getElementsByTagName(tag).item(0)?.textContent?.trim()
            val hash = text("nyaa:infoHash")?.lowercase()?.takeIf { it.length == 40 } ?: return@mapNotNull null
            FeedItem(
                title = text("title") ?: return@mapNotNull null,
                infoHash = hash,
                sizeBytes = parseSize(text("nyaa:size")),
                seeders = text("nyaa:seeders")?.toIntOrNull() ?: 0,
                trackers = listOf(TRACKER)
            )
        }
    }

    fun parseSize(value: String?): Long? {
        val match = Regex("""([\d.]+)\s*([KMGT])i?B""").find(value.orEmpty()) ?: return null
        val number = match.groupValues[1].toDoubleOrNull() ?: return null
        val power = "KMGT".indexOf(match.groupValues[2]) + 1
        return (number * Math.pow(1024.0, power.toDouble())).toLong()
    }
}

object AnimeOptions {
    const val DUAL_AUDIO_CHIP = "Dual audio"
    const val BATCH_CHIP = "Batch"

    fun chips(release: AnimeRelease): List<String> = buildList {
        if (release.isDualAudio) add(DUAL_AUDIO_CHIP)
        if (release.isBatch) add(BATCH_CHIP)
        release.group?.let(::add)
    }

    /**
     * A batch lists the size of the whole torrent, which would mislead the bitrate estimate: it is divided by the
     * episode count when that is known, otherwise left unknown.
     */
    fun toOption(item: FeedItem, release: AnimeRelease, source: String, baseUrl: String): TorrentOption {
        val range = release.episodes
        val count = if (range != null && range.last > range.first) range.last - range.first + 1
        else item.fileCount?.takeIf { it > 1 }
        val size = if (release.isBatch || (count ?: 1) > 1) count?.let { item.sizeBytes?.div(it) } else item.sizeBytes
        return TorrentOption(
            infoHash = item.infoHash,
            fileIdx = null,
            quality = TorrentParser.qualityOf(item.title),
            sizeBytes = size,
            seeders = item.seeders,
            label = item.title,
            source = source,
            trackers = item.trackers,
            addonBaseUrl = baseUrl,
            extraChips = chips(release),
            isPack = release.isBatch || (count ?: 1) > 1
        )
    }
}
