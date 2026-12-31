package com.shinibourne.dutchman.data.anime

import com.shinibourne.dutchman.AppConfig
import com.shinibourne.dutchman.data.logs.AppLog
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.IOException

/** One page of an episode list. */
data class FillerPage(val filler: Set<Int>, val hasNext: Boolean)

object FillerParser {
    private val adapter = Moshi.Builder().build()
        .adapter<Map<String, Any?>>(Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java))

    /** The number of an episode is its `mal_id`. */
    fun page(json: String): FillerPage {
        val root = adapter.fromJson(json) ?: throw IOException("Tenrai returned nothing")
        val episodes = root["data"] as? List<*> ?: throw IOException("Tenrai returned no episodes")
        val filler = episodes.mapNotNull { item ->
            val episode = item as? Map<*, *>
            (episode?.get("mal_id") as? Number)?.toInt()?.takeIf { episode["filler"] == true }
        }
        return FillerPage(filler.toSet(), (root["pagination"] as? Map<*, *>)?.get("has_next_page") == true)
    }
}

/**
 * Which episodes of an anime are filler, as MyAnimeList marks them, read through Tenrai (no key; 4 requests a second,
 * 120 a minute), which took over from Jikan and kept its format. Kept on disk per anime: the list of a finished show hardly changes.
 */
class FillerStore(
    private val folder: File,
    private val get: suspend (String) -> HttpResult = { AnimeHttp.execute(Request.Builder().url(it).build()) },
    private val now: () -> Long = System::currentTimeMillis,
    private val sleep: suspend (Long) -> Unit = { delay(it) }
) {
    /** Empty when nothing is marked, or nothing could be found out. [airing] shows are asked about more often. */
    suspend fun of(malId: Int, airing: Boolean): Set<Int> = withContext(Dispatchers.IO) {
        val file = File(folder, "$malId.txt")
        val maxAge = if (airing) AIRING_MS else FINISHED_MS
        if (file.isFile && now() - file.lastModified() < maxAge) read(file)?.let { return@withContext it }
        try {
            load(malId).also { save(file, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.w(TAG, "$malId: ${e.javaClass.simpleName}: ${e.message}")
            read(file).orEmpty()
        }
    }

    private suspend fun load(malId: Int): Set<Int> {
        val filler = sortedSetOf<Int>()
        var page = 1
        var retries = 0
        while (true) {
            val result = get("$URL/$malId/episodes?page=$page")
            // It passes its own trouble with MyAnimeList on as a 5xx, which is often gone a moment later.
            if ((result.code == 429 || result.code >= 500) && retries++ < MAX_RETRIES) {
                sleep((result.retryAfterSeconds ?: 2L).coerceIn(1L, 30L) * 1000)
                continue
            }
            if (result.code !in 200..299) throw IOException("HTTP ${result.code}")
            val part = FillerParser.page(result.body)
            filler += part.filler
            if (!part.hasNext || page >= MAX_PAGES) break
            page++
            sleep(PAUSE_MS)
        }
        AppLog.i(TAG, "$malId: ${filler.size} filler episodes, $page pages")
        return filler
    }

    private fun read(file: File): Set<Int>? =
        runCatching { file.readText().split(',').filter { it.isNotBlank() }.map { it.trim().toInt() }.toSet() }.getOrNull()

    private fun save(file: File, filler: Set<Int>) {
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(filler.joinToString(","))
        }.onFailure { AppLog.w(TAG, "Could not be saved: ${it.message}") }
    }

    companion object {
        private const val TAG = "Filler"
        private const val URL = "https://api.tenrai.org/v1/anime"
        private const val PAUSE_MS = 400L
        private const val MAX_RETRIES = 3
        /** 100 episodes each. */
        private const val MAX_PAGES = 30
        private const val DAY_MS = 24 * 60 * 60 * 1000L
        private const val AIRING_MS = 3 * DAY_MS
        private const val FINISHED_MS = 60 * DAY_MS

        val shared: FillerStore by lazy { FillerStore(File(AppConfig.filesDir, "filler")) }
    }
}
