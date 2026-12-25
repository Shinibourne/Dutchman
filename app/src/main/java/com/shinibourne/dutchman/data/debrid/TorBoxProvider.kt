package com.shinibourne.dutchman.data.debrid

import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.data.torrent.EpisodeTarget
import com.shinibourne.dutchman.data.torrent.MagnetUri
import kotlinx.coroutines.delay
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.ConcurrentHashMap

/**
 * TorBox. The client has no logging interceptor on purpose: requests carry the key. Torrent ids are remembered, so the
 * next episode of a pack only needs a new link.
 */
class TorBoxProvider(
    private val apiKey: String,
    private val client: OkHttpClient = DebridHttp.client,
    private val sleep: suspend (Long) -> Unit = { delay(it) }
) : DebridProvider {
    override val name = "TorBox"

    private val torrentIds = ConcurrentHashMap<String, Long>()

    override suspend fun account(): DebridAccount = TorBoxResponses.account(get(url("user/me")))

    override suspend fun checkCached(hashes: List<String>): Map<String, List<DebridFile>> {
        val found = HashMap<String, List<DebridFile>>()
        for (batch in HashBatches.of(hashes)) {
            val url = url("torrents/checkcached") {
                addQueryParameter("hash", batch.joinToString(","))
                addQueryParameter("format", "object")
                addQueryParameter("list_files", "true")
            }
            found.putAll(TorBoxResponses.cached(get(url)))
        }
        return found
    }

    override suspend fun resolve(option: TorrentOption, target: EpisodeTarget?): DebridLink {
        val hash = option.infoHash.lowercase()
        // A remembered torrent may have been removed from the account since: then it is added again.
        val known = torrentIds[hash]?.let { id -> torrent(id) }
        val id = known?.id ?: add(hash, option.trackers)
        torrentIds[hash] = id
        val torrent = known?.takeIf { it.ready } ?: awaitReady(id)
        val file = DebridFiles.pick(torrent.files, option.fileIdx, target)
        val fileId = file?.id ?: throw DebridException(TorBoxErrors.NOT_CACHED, "The file is not on TorBox")
        return DebridLink(requestLink(id, fileId), file.shortName, file.size, id, fileId)
    }

    override suspend fun refresh(link: DebridLink): DebridLink =
        link.copy(url = requestLink(link.torrentId, link.fileId))

    private suspend fun add(hash: String, trackers: List<String>): Long {
        val body = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("magnet", MagnetUri.build(hash, trackers))
            .addFormDataPart("seed", "3")
            .addFormDataPart("allow_zip", "false")
            .addFormDataPart("add_only_if_cached", "true")
            .build()
        val created = try {
            TorBoxResponses.createdId(call(authorized(url("torrents/createtorrent")).post(body).build()))
        } catch (e: DebridException) {
            if (e.code != TorBoxErrors.DUPLICATE) throw e
            null
        }
        return created ?: TorBoxResponses.torrents(get(myList(null))).firstOrNull { it.hash == hash }?.id
            ?: throw DebridException("NOT_FOUND", "TorBox did not add the torrent")
    }

    private suspend fun torrent(id: Long): TorBoxTorrent? = try {
        TorBoxResponses.torrents(get(myList(id))).firstOrNull { it.id == id }
    } catch (e: DebridException) {
        if (e.code != "ITEM_NOT_FOUND") throw e
        null
    }

    private suspend fun awaitReady(id: Long): TorBoxTorrent {
        repeat(READY_POLLS) { attempt ->
            if (attempt > 0) sleep(READY_POLL_MS)
            torrent(id)?.takeIf { it.ready }?.let { return it }
        }
        throw DebridException("NOT_READY", "TorBox is not ready")
    }

    private suspend fun requestLink(torrentId: Long, fileId: Int): String {
        val url = url("torrents/requestdl") {
            addQueryParameter("token", apiKey)
            addQueryParameter("torrent_id", torrentId.toString())
            addQueryParameter("file_id", fileId.toString())
            addQueryParameter("redirect", "false")
        }
        return TorBoxResponses.link(call(Request.Builder().url(url).build()))
    }

    private fun myList(id: Long?): HttpUrl = url("torrents/mylist") {
        addQueryParameter("bypass_cache", "true")
        if (id != null) addQueryParameter("id", id.toString())
    }

    private fun url(path: String, query: HttpUrl.Builder.() -> Unit = {}): HttpUrl =
        "$BASE_URL$path".toHttpUrl().newBuilder().apply(query).build()

    private fun authorized(url: HttpUrl): Request.Builder =
        Request.Builder().url(url).header("Authorization", "Bearer $apiKey")

    private suspend fun get(url: HttpUrl): Any? = call(authorized(url).build())

    /** Sends [request], retrying as [RetryPolicy] says, and returns the envelope's data. */
    private suspend fun call(request: Request): Any? {
        var retries = 0
        while (true) {
            try {
                val (status, body) = DebridHttp.send(client, request, name)
                return TorBoxResponses.data(status, body)
            } catch (e: DebridException) {
                sleep(RetryPolicy.delayMs(e.httpStatus, e.code, retries) ?: throw e)
                retries++
            }
        }
    }

    companion object {
        const val BASE_URL = "https://api.torbox.app/v1/api/"
        private const val READY_POLL_MS = 1_000L
        /** One poll a second, about 20 s. */
        private const val READY_POLLS = 21
    }
}
