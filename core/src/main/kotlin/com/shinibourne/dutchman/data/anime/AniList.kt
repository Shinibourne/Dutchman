package com.shinibourne.dutchman.data.anime

import com.shinibourne.dutchman.AppConfig
import com.shinibourne.dutchman.data.logs.AppLog
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.util.Calendar

/** One AniList `streamingEpisodes` entry; [title] usually reads "Episode 1 - Name". */
data class AnimeStreamingEpisode(val title: String, val thumbnail: String)

data class AnimeMedia(
    val id: Int,
    val english: String?,
    val romaji: String?,
    val synonyms: List<String> = emptyList(),
    /** coverImage.large: tiles. */
    val cover: String? = null,
    val banner: String? = null,
    val description: String = "",
    val genres: List<String> = emptyList(),
    /** AniList averageScore, 0..100. */
    val score: Int? = null,
    val format: String? = null,
    val episodes: Int? = null,
    val durationMinutes: Int? = null,
    val status: String? = null,
    val nextAiringEpisode: Int? = null,
    val nextAiringAtSeconds: Long? = null,
    /** "yyyy-MM-dd"; null until AniList knows at least the month. */
    val startDate: String? = null,
    /** Native-script title; only the detail query asks for it. Not used to search for sources. */
    val nativeTitle: String? = null,
    /** Only the detail query asks for these; empty for most titles. */
    val streamingEpisodes: List<AnimeStreamingEpisode> = emptyList(),
    /** coverImage.extraLarge: only for the detail hero when there is no banner. */
    val coverXl: String? = null,
    /** MyAnimeList's id; only the detail query asks for it. */
    val malId: Int? = null
) {
    val title: String get() = english ?: romaji ?: "Untitled"
    val allTitles: List<String> get() = (listOfNotNull(english, romaji) + synonyms).distinct()
    val isMovie: Boolean get() = format == "MOVIE"
    val runtimeSeconds: Int? get() = durationMinutes?.takeIf { it > 0 }?.times(60)

    /** Episodes that can be watched: up to the next airing one for ongoing shows. */
    val episodeCount: Int
        get() = nextAiringEpisode?.let { (it - 1).coerceAtLeast(0) } ?: episodes ?: 0
}

data class AnimeHome(val trending: List<AnimeMedia>, val season: List<AnimeMedia>, val popular: List<AnimeMedia>)

enum class AnimeRowKind(val label: String) {
    TRENDING("Trending on the high seas"), SEASON("This season's bounty"), POPULAR("Legendary treasure");

    fun of(home: AnimeHome): List<AnimeMedia> = when (this) {
        TRENDING -> home.trending
        SEASON -> home.season
        POPULAR -> home.popular
    }
}

data class AnimePage(val items: List<AnimeMedia>, val hasNext: Boolean)

object AniListParser {
    private val adapter = Moshi.Builder().build()
        .adapter<Map<String, Any?>>(Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java))

    fun home(json: String): AnimeHome {
        val data = data(json)
        return AnimeHome(page(data["trending"]), page(data["season"]), page(data["popular"]))
    }

    fun rowPage(json: String): AnimePage {
        val node = data(json)["results"]
        val info = (node as? Map<*, *>)?.get("pageInfo") as? Map<*, *>
        return AnimePage(page(node), info?.get("hasNextPage") == true)
    }

    fun search(json: String): List<AnimeMedia> = page(data(json)["results"])

    fun detail(json: String): AnimeMedia = media(data(json)["Media"]) ?: throw IOException("Anime not found")

    /** The related and recommended anime from an [AniListClient.extras] response. */
    fun extras(json: String, currentId: Int): AnimeExtras =
        AnimeExtrasMapper.map(data(json)["Media"] as? Map<*, *>, currentId)

    private fun data(json: String): Map<*, *> =
        adapter.fromJson(json)?.get("data") as? Map<*, *> ?: throw IOException("AniList returned no data")

    private fun page(node: Any?): List<AnimeMedia> =
        ((node as? Map<*, *>)?.get("media") as? List<*>).orEmpty().mapNotNull(::media)

    private fun media(node: Any?): AnimeMedia? {
        val m = node as? Map<*, *> ?: return null
        val id = int(m["id"]) ?: return null
        val title = m["title"] as? Map<*, *>
        val cover = m["coverImage"] as? Map<*, *>
        val next = m["nextAiringEpisode"] as? Map<*, *>
        return AnimeMedia(
            id = id,
            english = text(title?.get("english")),
            romaji = text(title?.get("romaji")),
            synonyms = strings(m["synonyms"]),
            cover = text(cover?.get("large")) ?: text(cover?.get("extraLarge")),
            coverXl = text(cover?.get("extraLarge")),
            banner = text(m["bannerImage"]),
            description = stripHtml(m["description"] as? String),
            genres = strings(m["genres"]),
            score = int(m["averageScore"]),
            format = text(m["format"]),
            episodes = int(m["episodes"]),
            durationMinutes = int(m["duration"]),
            status = text(m["status"]),
            nextAiringEpisode = int(next?.get("episode")),
            nextAiringAtSeconds = (next?.get("airingAt") as? Number)?.toLong(),
            startDate = date(m["startDate"] as? Map<*, *>),
            nativeTitle = text(title?.get("native")),
            malId = int(m["idMal"]),
            streamingEpisodes = (m["streamingEpisodes"] as? List<*>).orEmpty().mapNotNull { item ->
                val episode = item as? Map<*, *>
                val name = text(episode?.get("title"))
                val thumbnail = text(episode?.get("thumbnail"))
                if (name != null && thumbnail != null) AnimeStreamingEpisode(name, thumbnail) else null
            }
        )
    }

    private fun date(node: Map<*, *>?): String? {
        val year = int(node?.get("year")) ?: return null
        val month = int(node?.get("month")) ?: return null
        return "%04d-%02d-%02d".format(java.util.Locale.ROOT, year, month, int(node?.get("day")) ?: 1)
    }

    private fun int(v: Any?): Int? = (v as? Number)?.toInt()
    private fun text(v: Any?): String? = (v as? String)?.takeIf { it.isNotBlank() }
    private fun strings(v: Any?): List<String> = (v as? List<*>).orEmpty().mapNotNull(::text)

    fun stripHtml(html: String?): String =
        html.orEmpty()
            .replace("\r", "")
            .replace("\n", " ")
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
            .replace(Regex("<[^>]+>"), "")
            .let(::decodeEntities)
            .replace(Regex("[ \\t]+"), " ")
            .replace(Regex(" ?\n ?"), "\n")
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()

    private val ENTITY = Regex("&(#[0-9]{1,7}|#[xX][0-9a-fA-F]{1,6}|[a-zA-Z]{2,8});")
    private val NAMED_ENTITIES = mapOf(
        "quot" to "\"", "apos" to "'", "amp" to "&", "lt" to "<", "gt" to ">", "nbsp" to " ",
        "mdash" to "—", "ndash" to "–", "hellip" to "…",
        "lsquo" to "‘", "rsquo" to "’", "ldquo" to "“", "rdquo" to "”"
    )

    /** One pass, so "&amp;lt;" stays "&lt;". Unknown entities are left as written. */
    private fun decodeEntities(text: String): String = ENTITY.replace(text) { match ->
        val name = match.groupValues[1]
        val code = when {
            name.startsWith("#x") || name.startsWith("#X") -> name.drop(2).toIntOrNull(16)
            name.startsWith("#") -> name.drop(1).toIntOrNull()
            else -> null
        }
        when {
            code != null && Character.isValidCodePoint(code) -> String(Character.toChars(code))
            else -> NAMED_ENTITIES[name] ?: match.value
        }
    }
}

/**
 * AniList GraphQL client: 10 minute in-memory cache, waits out HTTP 429 using Retry-After.
 * The last home page is also kept in [homeFile], to show at once while a new one loads.
 */
class AniListClient(
    private val post: suspend (String) -> HttpResult = ::defaultPost,
    private val now: () -> Long = System::currentTimeMillis,
    private val sleep: suspend (Long) -> Unit = { delay(it) },
    private val homeFile: File? = null
) {
    private val cache = HashMap<String, Pair<Long, String>>()
    /** Related and recommended anime by id for the whole session. */
    private val extrasCache = HashMap<Int, AnimeExtras>()
    private val lock = Mutex()
    private val moshi = Moshi.Builder().build().adapter(Any::class.java)

    suspend fun home(): AnimeHome {
        val calendar = Calendar.getInstance()
        val (season, year) = seasonOf(calendar.get(Calendar.MONTH), calendar.get(Calendar.YEAR))
        val query = "query(\$season:MediaSeason,\$year:Int){" +
            "trending:Page(perPage:$ROW_PAGE_SIZE){media(type:ANIME,isAdult:false,sort:TRENDING_DESC){$FIELDS}}" +
            "season:Page(perPage:$ROW_PAGE_SIZE){media(type:ANIME,isAdult:false,season:\$season,seasonYear:\$year,sort:POPULARITY_DESC){$FIELDS}}" +
            "popular:Page(perPage:$ROW_PAGE_SIZE){media(type:ANIME,isAdult:false,sort:POPULARITY_DESC){$FIELDS}}}"
        val json = request(query, mapOf("season" to season, "year" to year))
        return AniListParser.home(json).also { if (it.trending.isNotEmpty()) saveHome(json) }
    }

    /** The home page of last time; null when there is none, or it is too old to be worth showing. */
    suspend fun savedHome(): AnimeHome? = withContext(Dispatchers.IO) {
        val file = homeFile?.takeIf { it.isFile && now() - it.lastModified() < SAVED_HOME_MS } ?: return@withContext null
        runCatching { AniListParser.home(file.readText()) }.getOrNull()?.takeIf { it.trending.isNotEmpty() }
    }

    private suspend fun saveHome(json: String) = withContext(Dispatchers.IO) {
        val file = homeFile ?: return@withContext
        runCatching {
            file.parentFile?.mkdirs()
            // Written next to it first: a half-written page must never replace a whole one.
            val part = File(file.path + ".part")
            part.writeText(json)
            if (!part.renameTo(file)) {
                file.writeText(json)
                part.delete()
            }
        }.onFailure { AppLog.w(TAG, "The home page could not be saved: ${it.message}") }
        Unit
    }

    /** Page [page] (from 1; page 1 is what [home] shows) of one home row's query. */
    suspend fun rowPage(row: AnimeRowKind, page: Int): AnimePage {
        val calendar = Calendar.getInstance()
        val (season, year) = seasonOf(calendar.get(Calendar.MONTH), calendar.get(Calendar.YEAR))
        val seasonal = row == AnimeRowKind.SEASON
        val params = if (seasonal) "\$page:Int,\$season:MediaSeason,\$year:Int" else "\$page:Int"
        val filter = when (row) {
            AnimeRowKind.TRENDING -> "sort:TRENDING_DESC"
            AnimeRowKind.SEASON -> "season:\$season,seasonYear:\$year,sort:POPULARITY_DESC"
            AnimeRowKind.POPULAR -> "sort:POPULARITY_DESC"
        }
        val query = "query($params){results:Page(page:\$page,perPage:$ROW_PAGE_SIZE){pageInfo{hasNextPage} " +
            "media(type:ANIME,isAdult:false,$filter){$FIELDS}}}"
        val variables: Map<String, Any> =
            if (seasonal) mapOf("page" to page, "season" to season, "year" to year) else mapOf("page" to page)
        return AniListParser.rowPage(request(query, variables))
    }

    /** Page [page] (from 1) of the anime matching [filter], the arguments of `media(...)`. */
    suspend fun browse(filter: String, page: Int): AnimePage {
        val query = "query(\$page:Int){results:Page(page:\$page,perPage:30){pageInfo{hasNextPage} " +
            "media($filter){$FIELDS}}}"
        return AniListParser.rowPage(request(query, mapOf("page" to page)))
    }

    suspend fun search(text: String): List<AnimeMedia> {
        val query = "query(\$q:String){results:Page(perPage:30){" +
            "media(type:ANIME,isAdult:false,search:\$q,sort:SEARCH_MATCH){$FIELDS}}}"
        return AniListParser.search(request(query, mapOf("q" to text)))
    }

    suspend fun detail(id: Int): AnimeMedia {
        val query = "query(\$id:Int){Media(id:\$id,type:ANIME){$DETAIL_FIELDS}}"
        return AniListParser.detail(request(query, mapOf("id" to id)))
    }

    /** Related and recommended anime of [id]; its own query, so the details do not wait for it. */
    suspend fun extras(id: Int): AnimeExtras {
        lock.withLock { extrasCache[id] }?.let { return it }
        val query = "query(\$id:Int){Media(id:\$id,type:ANIME){id " +
            "relations{edges{relationType node{$NODE_FIELDS}}} " +
            "recommendations(sort:RATING_DESC,perPage:${AnimeExtrasMapper.MAX_RECOMMENDATIONS}){" +
            "nodes{mediaRecommendation{$NODE_FIELDS}}}}}"
        return AniListParser.extras(request(query, mapOf("id" to id)), id)
            .also { extras -> lock.withLock { extrasCache[id] = extras } }
    }

    private suspend fun request(query: String, variables: Map<String, Any>): String {
        val body = moshi.toJson(mapOf("query" to query, "variables" to variables))
        lock.withLock {
            cache[body]?.let { (at, value) -> if (now() - at < CACHE_MS) return value }
        }
        var attempt = 0
        while (true) {
            val started = System.nanoTime()
            fun took() = (System.nanoTime() - started) / 1_000_000
            val result = try {
                post(body)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.w(TAG, "No answer after ${took()} ms: ${e.javaClass.simpleName}: ${e.message}")
                throw e
            }
            AppLog.i(TAG, "HTTP ${result.code} in ${took()} ms" + (result.retryAfterSeconds?.let { ", asks to wait $it s" } ?: ""))
            if (result.code == 429 && attempt++ < MAX_RETRIES) {
                sleep((result.retryAfterSeconds ?: 60L).coerceIn(1L, 90L) * 1000)
                continue
            }
            if (result.code !in 200..299) throw IOException("AniList error (HTTP ${result.code})")
            lock.withLock { cache[body] = now() to result.body }
            return result.body
        }
    }

    companion object {
        const val ROW_PAGE_SIZE = 20
        private const val URL = "https://graphql.anilist.co"
        private const val CACHE_MS = 10 * 60 * 1000L
        private const val MAX_RETRIES = 2
        private const val SAVED_HOME_MS = 14 * 24 * 60 * 60 * 1000L
        private const val TAG = "AniList"
        private const val FIELDS = "id title{english romaji} synonyms coverImage{extraLarge large} bannerImage " +
            "description genres averageScore format episodes duration status startDate{year month day} nextAiringEpisode{episode airingAt}"

        /** What a related or recommended anime card needs. */
        private const val NODE_FIELDS = "id type format title{english romaji} coverImage{large} startDate{year}"

        /** [FIELDS] plus what only the detail page shows. A second `title` selection merges with the first. */
        private const val DETAIL_FIELDS = "$FIELDS idMal title{native} streamingEpisodes{title thumbnail}"

        /** [month] is zero-based, as in [Calendar]. */
        fun seasonOf(month: Int, year: Int): Pair<String, Int> = when (month) {
            0, 1, 2 -> "WINTER" to year
            3, 4, 5 -> "SPRING" to year
            6, 7, 8 -> "SUMMER" to year
            else -> "FALL" to year
        }

        private suspend fun defaultPost(body: String): HttpResult =
            AnimeHttp.execute(
                Request.Builder().url(URL)
                    .header("Accept", "application/json")
                    .post(body.toRequestBody("application/json".toMediaType()))
                    .build()
            )

        val shared: AniListClient by lazy {
            AniListClient(homeFile = File(AppConfig.cacheDir, "anime-home.json"))
        }
    }
}
