package com.shinibourne.dutchman.data.anime

import com.squareup.moshi.JsonReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import okio.BufferedSource
import okio.buffer
import okio.source
import java.io.File
import java.io.IOException

data class AnimeIds(
    val kitsuId: Int? = null,
    val imdbId: String? = null,
    val tmdbId: Int? = null,
    val anidbId: Int? = null,
    val tvdbSeason: Int? = null
)

/** Parses Fribb's anime-list-full.json into anilist_id -> ids, streaming (the file is several MB). */
object FribbParser {
    fun parse(source: BufferedSource): Map<Int, AnimeIds> {
        val result = HashMap<Int, AnimeIds>()
        val reader = JsonReader.of(source)
        reader.beginArray()
        while (reader.hasNext()) {
            val entry = reader.readJsonValue() as? Map<*, *> ?: continue
            val anilist = int(entry["anilist_id"]) ?: continue
            val tmdb = entry["themoviedb_id"]
            result[anilist] = AnimeIds(
                kitsuId = int(entry["kitsu_id"]),
                imdbId = first(entry["imdb_id"]),
                tmdbId = if (tmdb is Map<*, *>) int(tmdb["tv"]) ?: int((tmdb["movie"] as? List<*>)?.firstOrNull() ?: tmdb["movie"])
                else int(tmdb),
                anidbId = int(entry["anidb_id"]),
                tvdbSeason = int((entry["season"] as? Map<*, *>)?.get("tvdb"))
            )
        }
        reader.endArray()
        return result
    }

    private fun int(v: Any?): Int? = when (v) {
        is Number -> v.toInt()
        is String -> v.toIntOrNull()
        else -> null
    }

    private fun first(v: Any?): String? =
        (if (v is List<*>) v.firstOrNull() else v)?.let { it as? String }?.takeIf { it.isNotBlank() }
}

/** Downloads the mapping on first use, refreshes it after 7 days, falls back to a stale copy, parses once. */
class AnimeMappingStore(
    private val file: File,
    private val download: suspend (File) -> Unit = ::downloadList,
    private val now: () -> Long = System::currentTimeMillis
) {
    private val lock = Mutex()
    @Volatile
    private var parsed: Map<Int, AnimeIds>? = null

    /** Null when the id is unknown or no list could be obtained. */
    suspend fun idsFor(anilistId: Int): AnimeIds? = load()?.get(anilistId)

    private suspend fun load(): Map<Int, AnimeIds>? = lock.withLock {
        parsed?.let { return@withLock it }
        withContext(Dispatchers.IO) {
            if (!file.exists() || now() - file.lastModified() > MAX_AGE_MS) refresh()
            if (!file.exists()) null else try {
                parse(file).also { parsed = it }
            } catch (e: Exception) {
                file.delete() // corrupt: fetch again next time
                null
            }
        }
    }

    private suspend fun refresh() {
        val temp = File(file.path + ".tmp")
        try {
            file.parentFile?.mkdirs()
            download(temp)
            parse(temp) // never replace a good copy with a broken one
            if (!temp.renameTo(file)) throw IOException("Could not store the anime list")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Keep whatever is cached.
        } finally {
            temp.delete()
        }
    }

    private fun parse(from: File): Map<Int, AnimeIds> = from.source().buffer().use(FribbParser::parse)

    companion object {
        const val FILE_NAME = "anime-list-full.json"
        private const val URL = "https://raw.githubusercontent.com/Fribb/anime-lists/master/anime-list-full.json"
        private const val MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000

        private suspend fun downloadList(target: File) {
            AnimeHttp.call(Request.Builder().url(URL).build()) { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                val body = response.body ?: throw IOException("Empty body")
                target.outputStream().use { body.byteStream().copyTo(it) }
            }
        }

        @Volatile
        private var instance: AnimeMappingStore? = null

        fun get(filesDir: File): AnimeMappingStore =
            instance ?: synchronized(this) {
                instance ?: AnimeMappingStore(File(filesDir, FILE_NAME)).also { instance = it }
            }
    }
}
