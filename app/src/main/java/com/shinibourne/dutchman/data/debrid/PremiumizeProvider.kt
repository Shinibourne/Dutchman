package com.shinibourne.dutchman.data.debrid

import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.torrent.EpisodeTarget
import com.shinibourne.dutchman.data.torrent.MagnetUri
import kotlinx.coroutines.delay
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap

/**
 * Premiumize, built from https://www.premiumize.me/api and not yet run against a real account. There is no torrent id:
 * `transfer/directdl` gives every file with its link, kept per hash for 30 minutes so the next episode of a pack needs
 * no new call.
 */
class PremiumizeProvider(
    private val apiKey: String,
    private val client: OkHttpClient = DebridHttp.client,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val nowMs: () -> Long = System::currentTimeMillis
) : DebridProvider {
    override val name = DebridService.PREMIUMIZE.label

    private class Listing(val at: Long, val items: List<PremiumizeItem>, val trackers: List<String>)

    private val listings = ConcurrentHashMap<String, Listing>()

    override suspend fun account(): DebridAccount =
        PremiumizeResponses.account(call(request("account/info").build()), nowMs())

    /** Premiumize lists no files here, so a cached hash maps to [DebridFiles.UNLISTED]. */
    override suspend fun checkCached(hashes: List<String>): Map<String, List<DebridFile>> {
        val found = HashMap<String, List<DebridFile>>()
        for (batch in HashBatches.of(hashes)) {
            val form = FormBody.Builder().apply { batch.forEach { add("items[]", it) } }.build()
            val body = call(request("cache/check").post(form).build())
            PremiumizeResponses.cached(body, batch).forEach { found[it] = DebridFiles.UNLISTED }
        }
        return found
    }

    override suspend fun resolve(option: TorrentOption, target: EpisodeTarget?): DebridLink {
        val hash = option.infoHash.lowercase()
        val listing = listings[hash]?.takeIf { nowMs() - it.at < CachedFilesCache.TTL_MS }
            ?: list(hash, option.trackers)
        // No ids: content order is not the torrent's file order, so fileIdx must never match.
        val files = listing.items.map { DebridFile(null, it.path, it.path.substringAfterLast('/'), it.size) }
        val file = DebridFiles.pick(files, option.fileIdx, target)
            ?: throw DebridException("NO_FILE", "The file is not in this Premiumize torrent")
        return link(hash, listing.items[files.indexOfFirst { it === file }])
    }

    override suspend fun refresh(link: DebridLink): DebridLink {
        val items = list(link.hash, listings[link.hash]?.trackers.orEmpty()).items
        val item = items.firstOrNull { it.path == link.path }
            ?: throw DebridException("NO_FILE", "The file is no longer on Premiumize")
        return link(link.hash, item)
    }

    private fun link(hash: String, item: PremiumizeItem) = DebridLink(
        url = item.link,
        fileName = item.path.substringAfterLast('/'),
        size = item.size,
        hash = hash,
        path = item.path
    )

    private suspend fun list(hash: String, trackers: List<String>): Listing {
        val form = FormBody.Builder().add("src", MagnetUri.build(hash, trackers)).build()
        val items = PremiumizeResponses.content(call(request("transfer/directdl").post(form).build()))
        if (items.isEmpty()) throw DebridException("NO_FILE", "Premiumize returned no files")
        return Listing(nowMs(), items, trackers).also { listings[hash] = it }
    }

    private fun request(path: String): Request.Builder =
        Request.Builder().url("$BASE_URL$path").header("Authorization", "Bearer $apiKey")

    /** Sends [request], retrying as [RetryPolicy] says, and returns the envelope. */
    private suspend fun call(request: Request): Map<*, *> {
        var retries = 0
        while (true) {
            try {
                val (status, text) = DebridHttp.send(client, request, name)
                return PremiumizeResponses.body(status, text)
            } catch (e: DebridException) {
                sleep(RetryPolicy.delayMs(e.httpStatus, e.code, retries) ?: throw e)
                retries++
            }
        }
    }

    companion object {
        const val BASE_URL = "https://www.premiumize.me/api/"
    }
}
