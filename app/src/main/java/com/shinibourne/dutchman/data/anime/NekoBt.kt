package com.shinibourne.dutchman.data.anime

import com.shinibourne.dutchman.data.addon.TorrentOption
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import okhttp3.Request
import org.w3c.dom.Element
import java.net.URLDecoder
import java.net.URLEncoder
import javax.xml.parsers.DocumentBuilderFactory

/** The source answered but cannot be used right now (blocked, rate limited, or an HTML page instead of XML). */
class SourceUnavailableException(reason: String) : Exception(reason)

data class NekoBtItem(
    /** Release name without the "{Tags:...}" block. */
    val feed: FeedItem,
    val anilistId: Int?,
    val audioLanguages: Set<String>,
    val subtitleLanguages: Set<String>
)

object NekoBtParser {
    // Android (ICU) needs the literal braces escaped.
    private val tags = Regex("""\s*\{Tags:([^\}]*)\}""")
    private val btih = Regex("""(?i)xt=urn:btih:([0-9a-f]{40})""")
    private val hex = Regex("""[0-9a-f]{40}""")

    fun parse(xml: String): List<NekoBtItem> {
        val body = xml.removePrefix("﻿").trim()
        if (!body.startsWith("<?xml") && !body.startsWith("<rss")) throw SourceUnavailableException("not XML")
        if ("<!DOCTYPE" in body) throw SourceUnavailableException("unexpected document type")
        val document = try {
            DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(body.byteInputStream())
        } catch (e: Exception) {
            throw SourceUnavailableException("malformed XML")
        }
        // A Torznab <error/> document is XML too.
        if (document.documentElement.tagName != "rss") throw SourceUnavailableException("not an RSS feed")
        val items = document.getElementsByTagName("item")
        return (0 until items.length).mapNotNull { item(items.item(it) as Element) }
    }

    private fun item(element: Element): NekoBtItem? {
        fun elements(tag: String): List<Element> =
            element.getElementsByTagName(tag).let { list -> (0 until list.length).map { list.item(it) as Element } }
        fun text(tag: String) = elements(tag).firstOrNull()?.textContent?.trim()
        val attrs = elements("torznab:attr").associate { it.getAttribute("name") to it.getAttribute("value") }

        val magnet = listOfNotNull(attrs["magneturl"], elements("enclosure").firstOrNull()?.getAttribute("url"), text("link"))
            .firstOrNull { it.startsWith("magnet:") }
        val hash = (attrs["infohash"] ?: magnet?.let { btih.find(it)?.groupValues?.get(1) })
            ?.trim()?.lowercase()?.takeIf { hex.matches(it) } ?: return null
        val title = text("title") ?: return null
        val trackers = magnet.orEmpty().substringAfter('?', "").split('&')
            .filter { it.startsWith("tr=") }
            .mapNotNull { runCatching { URLDecoder.decode(it.removePrefix("tr="), "UTF-8") }.getOrNull() }

        val fields = tags.find(title)?.groupValues?.get(1).orEmpty().split(';')
            .filter { '=' in it }
            .associate { it.substringBefore('=').trim() to it.substringAfter('=') }
        fun languages(key: String) =
            fields[key].orEmpty().split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.toSet()

        return NekoBtItem(
            feed = FeedItem(
                title = tags.replace(title, "").trim(),
                infoHash = hash,
                sizeBytes = (attrs["size"] ?: text("size"))?.toLongOrNull()?.takeIf { it > 0 },
                seeders = attrs["seeders"]?.toIntOrNull() ?: 0,
                trackers = trackers
            ),
            anilistId = attrs["anilistid"]?.toIntOrNull(),
            audioLanguages = languages("A"),
            subtitleLanguages = languages("F")
        )
    }
}

/** nekoBT's keyless Torznab search. */
class NekoBtSource(
    private val fetch: suspend (String) -> HttpResult = { AnimeHttp.execute(Request.Builder().url(it).build()) }
) : AnimeSource {
    override val id = "nekobt"

    override suspend fun search(query: AnimeQuery): List<TorrentOption> = coroutineScope {
        // Episode queries, plus the bare titles to catch season batches (movies: the titles only).
        val queries = (titleQueries(query.media, query.episode) + titleQueries(query.media, null)).distinct()
        val results = queries.map { q ->
            async {
                try {
                    Result.success(request(q))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Result.failure(e)
                }
            }
        }.awaitAll()
        // One failing query never sinks the others.
        if (results.isNotEmpty() && results.all { it.isFailure }) throw results.first().exceptionOrNull()!!
        results.flatMap { it.getOrDefault(emptyList()) }
            .distinctBy { it.feed.infoHash }
            .mapNotNull { toOption(it, query) }
    }

    private suspend fun request(q: String): List<NekoBtItem> {
        val result = fetch("$BASE/api/torznab/api?t=search&q=${URLEncoder.encode(q, "UTF-8")}")
        if (result.code in listOf(401, 403, 429)) throw SourceUnavailableException("HTTP ${result.code}")
        if (result.code !in 200..299) throw java.io.IOException("HTTP ${result.code} from nekoBT")
        return NekoBtParser.parse(result.body)
    }

    private fun toOption(item: NekoBtItem, query: AnimeQuery): TorrentOption? {
        val option = if (item.anilistId == null) {
            filterByTitle(listOf(item.feed), query, SOURCE, BASE).firstOrNull()
        } else {
            // The id identifies the show, so only the episode needs checking.
            val release = AnimeNameParser.parse(item.feed.title)
            val episode = query.episode
            val contains = episode == null || release.episodes?.contains(episode) ?: release.isBatch
            val unwantedExtra = release.isExtra && query.media.format !in setOf("OVA", "SPECIAL")
            if (item.anilistId != query.media.id || unwantedExtra || !contains) null
            else AnimeOptions.toOption(item.feed, release, SOURCE, BASE)
        } ?: return null
        val tagChips = buildList {
            if ("ja" in item.audioLanguages && "en" in item.audioLanguages) add(AnimeOptions.DUAL_AUDIO_CHIP)
            if ("en" in item.subtitleLanguages) add(ENGLISH_SUBS_CHIP)
        }
        return option.copy(extraChips = (tagChips + option.extraChips).distinct())
    }

    companion object {
        const val ENGLISH_SUBS_CHIP = "Eng subs"
        private const val SOURCE = "nekoBT"
        private const val BASE = "https://nekobt.to"
    }
}
