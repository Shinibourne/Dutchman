package com.shinibourne.dutchman.data.anime

import com.shinibourne.dutchman.data.addon.AddonApi
import com.shinibourne.dutchman.data.addon.AddonRegistry
import com.shinibourne.dutchman.data.addon.AddonUrls
import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.addon.TorrentParser
import com.shinibourne.dutchman.data.api.NetworkClient
import com.shinibourne.dutchman.data.torrent.EpisodeTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout
import java.net.URLEncoder
import java.util.Locale

/** [episode] is null for movies. [ids] is null when no mapping is available. */
data class AnimeQuery(val media: AnimeMedia, val episode: Int?, val ids: AnimeIds?)

interface AnimeSource {
    val id: String
    /** Throws on failure; returns an empty list when the source does not apply. */
    suspend fun search(query: AnimeQuery): List<TorrentOption>
}

class KitsuTorrentioSource(
    private val api: AddonApi = NetworkClient.addonApi,
    private val base: String = AddonRegistry.DEFAULT_TORRENTIO
) : AnimeSource {
    override val id = "torrentio"

    override suspend fun search(query: AnimeQuery): List<TorrentOption> {
        val kitsu = query.ids?.kitsuId?.toString() ?: return emptyList()
        val url = query.episode?.let { AddonUrls.kitsuEpisode(base, kitsu, it) }
            ?: AddonUrls.kitsuMovie(base, kitsu)
        return TorrentParser.parseAll(api.getStreams(url), base).map { option ->
            val release = AnimeNameParser.parse(option.label)
            // Torrentio already resolved the file and its size; only the chips come from the name.
            option.copy(extraChips = AnimeOptions.chips(release))
        }
    }
}

internal fun titleQueries(media: AnimeMedia, episode: Int?): List<String> =
    listOfNotNull(media.english, media.romaji)
        .map { title -> episode?.let { "$title %02d".format(Locale.ROOT, it) } ?: title }
        .distinct()

private fun encode(value: String) = URLEncoder.encode(value, "UTF-8")

class AnimeToshoSource(private val fetch: suspend (String) -> String = AnimeHttp::getText) : AnimeSource {
    override val id = "animetosho"

    override suspend fun search(query: AnimeQuery): List<TorrentOption> {
        val anidb = query.ids?.anidbId
        if (anidb != null) {
            // Keyed by id, so only the episode needs checking.
            val byId = AnimeToshoParser.parse(fetch("$BASE?aid=$anidb")).mapNotNull { item ->
                val release = AnimeNameParser.parse(item.title)
                val episode = query.episode
                val contains = episode == null ||
                    release.episodes?.contains(episode) ?: release.isBatch
                if (release.isExtra && query.media.format !in setOf("OVA", "SPECIAL")) null
                else if (!contains) null
                else AnimeOptions.toOption(item, release, "AnimeTosho", BASE)
            }
            if (byId.isNotEmpty()) return byId
        }
        return titleQueries(query.media, query.episode).flatMap { q ->
            filterByTitle(AnimeToshoParser.parse(fetch("$BASE?q=${encode(q)}")), query, "AnimeTosho", BASE)
        }
    }

    private companion object {
        const val BASE = "https://feed.animetosho.xyz/json"
    }
}

class NyaaSource(private val fetch: suspend (String) -> String = AnimeHttp::getText) : AnimeSource {
    override val id = "nyaa"

    override suspend fun search(query: AnimeQuery): List<TorrentOption> = coroutineScope {
        titleQueries(query.media, query.episode).map { q ->
            async {
                filterByTitle(NyaaRssParser.parse(fetch("$BASE&q=${encode(q)}")), query, "Nyaa", BASE)
            }
        }.awaitAll().flatten()
    }

    private companion object {
        const val BASE = "https://nyaa.si/?page=rss&c=1_2&f=0"
    }
}

internal fun filterByTitle(
    items: List<FeedItem>,
    query: AnimeQuery,
    source: String,
    baseUrl: String
): List<TorrentOption> = items.mapNotNull { item ->
    val release = AnimeNameParser.parse(item.title)
    if (AnimeTitles.accepts(release, query.media.allTitles, query.episode, query.ids?.tvdbSeason)) {
        AnimeOptions.toOption(item, release, source, baseUrl)
    } else null
}

/** Runs the anime sources in parallel with a timeout each; failures stay isolated. */
class AnimeSourceRegistry(
    private val sources: List<AnimeSource> = listOf(KitsuTorrentioSource(), AnimeToshoSource(), NyaaSource(), NekoBtSource()),
    private val timeoutMs: Long = TIMEOUT_MS
) {
    suspend fun search(query: AnimeQuery): List<TorrentOption> = coroutineScope {
        val attempts = sources.map { source ->
            async {
                attemptSource("AnimeSources", source.id, timeoutMs, "episode=${query.episode}") { source.search(query) }
            }
        }.awaitAll()
        if (attempts.isNotEmpty() && attempts.all { it.isFailure }) {
            throw attempts.first().exceptionOrNull() ?: IllegalStateException("All sources failed")
        }
        val target = query.episode?.let {
            EpisodeTarget(it, AnimeTitles.seasonOf(query.media.allTitles) ?: query.ids?.tvdbSeason)
        }
        TorrentParser.rank(
            attempts.flatMap { it.getOrDefault(emptyList()) }
                .map {
                    it.copy(
                        runtimeSeconds = query.media.runtimeSeconds,
                        target = target,
                        isPack = query.episode != null &&
                            (it.isPack || AnimeOptions.BATCH_CHIP in it.extraChips)
                    )
                }
        )
    }

    private companion object {
        const val TIMEOUT_MS = 10_000L
    }
}

/**
 * Runs one source with its own timeout; a failure comes back as a [Result] instead of cancelling the others.
 * Logs "{id}: N results in X ms".
 */
internal suspend fun attemptSource(
    tag: String,
    id: String,
    timeoutMs: Long,
    detail: String,
    block: suspend () -> List<TorrentOption>
): Result<List<TorrentOption>> {
    val started = System.nanoTime()
    val result = try {
        // Off the main thread: feeds are parsed with regexes and XML/JSON readers. The timeout sits inside the
        // switch so it runs on real time (under runTest, an outer timeout would use the virtual clock and fire
        // at once while the work runs on Dispatchers.Default).
        Result.success(withContext(Dispatchers.Default) { withTimeout(timeoutMs) { block() } })
    } catch (e: TimeoutCancellationException) {
        Result.failure(e)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.failure(e)
    }
    val ms = (System.nanoTime() - started) / 1_000_000
    // android.util.Log is not available in local unit tests.
    runCatching {
        result.fold(
            { android.util.Log.i(tag, "$id: ${it.size} results in $ms ms ($detail)") },
            {
                if (it is SourceUnavailableException) {
                    android.util.Log.i(tag, "$id: 0 results in $ms ms (unavailable: ${it.message})")
                } else {
                    android.util.Log.w(tag, "$id: failed after $ms ms: ${it.javaClass.simpleName}: ${it.message}")
                }
            }
        )
    }
    return result
}
