package com.shinibourne.dutchman.data.repository

import com.shinibourne.dutchman.data.addon.AddonApi
import com.shinibourne.dutchman.data.addon.AddonRegistry
import com.shinibourne.dutchman.data.addon.AddonUrls
import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.addon.TorrentParser
import com.shinibourne.dutchman.data.api.NetworkClient
import com.shinibourne.dutchman.data.api.TmdbApi
import com.shinibourne.dutchman.data.anime.attemptSource
import com.shinibourne.dutchman.data.asia.AsianOrigin
import com.shinibourne.dutchman.data.asia.LiveActionQuery
import com.shinibourne.dutchman.data.asia.NyaaLiveActionSource
import com.shinibourne.dutchman.data.scraper.MediaQuery
import com.shinibourne.dutchman.data.scraper.ScraperRegistry
import com.shinibourne.dutchman.data.torrent.EpisodeTarget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout
import java.net.URI

class StreamRepository(
    private val tmdbApi: TmdbApi = NetworkClient.tmdbApi,
    private val addonApi: AddonApi = NetworkClient.addonApi,
    private val registry: AddonRegistry = AddonRegistry(),
    val scrapers: ScraperRegistry = ScraperRegistry(),
    private val sourceTimeoutMs: Long = SOURCE_TIMEOUT_MS,
    private val liveAction: NyaaLiveActionSource = NyaaLiveActionSource(),
    private val liveActionTimeoutMs: Long = LIVE_ACTION_TIMEOUT_MS
) {
    suspend fun resolveMovieTorrents(tmdbId: Int): List<TorrentOption> {
        // Unreleased titles often have no IMDb id yet: that is "nothing found", not a failed search.
        val imdbId = tmdbApi.getMovieExternalIds(tmdbId).imdbId?.takeIf { it.isNotBlank() }
        val details = optional { tmdbApi.getMovieDetails(tmdbId) }
        val year = yearOf(details?.releaseDate)
        val live = details?.takeIf { AsianOrigin.isAsian(it.originCountry) }?.let {
            LiveActionQuery(tmdbId, it.title, it.originalTitle, year)
        }
        if (imdbId == null && live == null) return emptyList()
        val mq = imdbId?.let { MediaQuery(imdbId = it, title = details?.title.orEmpty(), year = year) }
        val runtimeSeconds = details?.runtime?.takeIf { it > 0 }?.times(60)
        return query(mq, live, runtimeSeconds) { base -> AddonUrls.movie(base, imdbId.orEmpty()) }
    }

    suspend fun resolveTvTorrents(tmdbId: Int, season: Int, episode: Int): List<TorrentOption> {
        // Unreleased titles often have no IMDb id yet: that is "nothing found", not a failed search.
        val imdbId = tmdbApi.getTvExternalIds(tmdbId).imdbId?.takeIf { it.isNotBlank() }
        val details = optional { tmdbApi.getTvDetails(tmdbId) }
        val year = yearOf(details?.firstAirDate)
        val live = details?.takeIf { AsianOrigin.isAsian(it.originCountry) }?.let {
            LiveActionQuery(tmdbId, it.name, it.originalName, year, season, episode)
        }
        if (imdbId == null && live == null) return emptyList()
        val mq = imdbId?.let {
            MediaQuery(imdbId = it, title = details?.name.orEmpty(), year = year, season = season, episode = episode)
        }
        val runtimeSeconds = optional { tmdbApi.getTvSeason(tmdbId, season) }
            ?.episodes?.firstOrNull { it.episodeNumber == episode }
            ?.runtime?.takeIf { it > 0 }?.times(60)
        val options = query(mq, live, runtimeSeconds) { base ->
            AddonUrls.episode(base, imdbId.orEmpty(), season, episode)
        }
        // Asian titles keep their own targets (set by Nyaa live action only).
        if (live != null) return options
        val target = EpisodeTarget(episode, season, isTv = true)
        return options.map { it.copy(target = target) }
    }

    private suspend fun <T> optional(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /**
     * Runs addons and scrapers in parallel, each with its own timeout; one failing source never sinks the rest.
     * [mq] is null without an IMDb id; [live] is set for Asian titles and adds Nyaa live action.
     */
    private suspend fun query(
        mq: MediaQuery?,
        live: LiveActionQuery?,
        runtimeSeconds: Int?,
        urlFor: (String) -> String
    ): List<TorrentOption> =
        coroutineScope {
            val isTvEpisode = live?.isTv == true || mq?.isTv == true
            val addonJobs = if (mq == null) emptyList() else registry.addons.map { base ->
                async {
                    logged(sourceIdOf(base), isTvEpisode) {
                        attempt { TorrentParser.parseAll(addonApi.getStreams(urlFor(base)), base) }
                    }
                }
            }
            val scraperJobs = if (mq == null) emptyList() else scrapers.enabledFor(mq)
                .map { s -> async { logged(s.id, isTvEpisode) { attempt { s.search(mq) } } } }
            val liveJobs = listOfNotNull(live?.let { q ->
                async {
                    logged(liveAction.id, isTvEpisode) {
                        attemptSource("AsianSources", liveAction.id, liveActionTimeoutMs, "episode=${q.episode}") {
                            liveAction.search(q)
                        }
                    }
                }
            })
            val attempts = (addonJobs + scraperJobs + liveJobs).map { it.await() }
            if (attempts.isNotEmpty() && attempts.all { it.isFailure }) {
                throw attempts.first().exceptionOrNull() ?: IllegalStateException("All sources failed")
            }
            val ranked = TorrentParser.rank(
                attempts.flatMap { it.getOrDefault(emptyList()) }.map {
                    // TV episodes prefer single releases over packs; movies don't.
                    it.copy(runtimeSeconds = runtimeSeconds, isPack = isTvEpisode && it.isPack)
                }
            )
            ranked
        }

    /** One "TvSources" line per source of a TV search. Never logs URLs, hashes or trackers. */
    private suspend fun logged(
        sourceId: String,
        enabled: Boolean,
        block: suspend () -> Result<List<TorrentOption>>
    ): Result<List<TorrentOption>> {
        val started = System.nanoTime()
        val result = block()
        if (enabled) {
            val ms = (System.nanoTime() - started) / 1_000_000
            logTv(
                result.fold(
                    { "$sourceId ok count=${it.size} ms=$ms" },
                    { "$sourceId fail ${it.javaClass.simpleName} ms=$ms" }
                )
            )
        }
        return result
    }

    private fun logTv(line: String) {
        // android.util.Log is not available in local unit tests.
        runCatching { android.util.Log.i("TvSources", line) }
    }

    /** Host only: an addon URL's path can carry configuration. */
    private fun sourceIdOf(baseUrl: String): String =
        runCatching { URI(baseUrl).host }.getOrNull() ?: "addon"

    private suspend fun attempt(block: suspend () -> List<TorrentOption>): Result<List<TorrentOption>> =
        try {
            Result.success(withTimeout(sourceTimeoutMs) { block() })
        } catch (e: TimeoutCancellationException) {
            Result.failure(e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }

    private fun yearOf(date: String?): Int? = date?.take(4)?.toIntOrNull()

    companion object {
        const val SOURCE_TIMEOUT_MS = 8_000L
        const val LIVE_ACTION_TIMEOUT_MS = 10_000L
    }
}
