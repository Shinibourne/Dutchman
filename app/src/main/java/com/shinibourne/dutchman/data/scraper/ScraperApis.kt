package com.shinibourne.dutchman.data.scraper

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import retrofit2.http.GET
import retrofit2.http.Url

/** Each domain is a single constant; change it here if a mirror moves. */
const val APIBAY_BASE_URL = "https://apibay.org"
const val EZTV_BASE_URL = "https://eztvx.to"

interface ApibayApi {
    /** [url] is the full URL, e.g. {APIBAY_BASE_URL}/q.php?q=... */
    @GET
    suspend fun search(@Url url: String): List<ApibayItem>
}

interface EztvApi {
    /** [url] is the full URL, e.g. {EZTV_BASE_URL}/api/get-torrents?imdb_id=... */
    @GET
    suspend fun getTorrents(@Url url: String): EztvResponse
}

/** apibay returns every numeric field as a string; "no results" is a single row with id "0". */
@JsonClass(generateAdapter = true)
data class ApibayItem(
    @Json(name = "id") val id: String? = null,
    @Json(name = "name") val name: String? = null,
    @Json(name = "info_hash") val infoHash: String? = null,
    @Json(name = "seeders") val seeders: String? = null,
    @Json(name = "leechers") val leechers: String? = null,
    @Json(name = "size") val size: String? = null,
    @Json(name = "imdb") val imdb: String? = null
)

@JsonClass(generateAdapter = true)
data class EztvResponse(
    @Json(name = "torrents_count") val torrentsCount: Int = 0,
    @Json(name = "torrents") val torrents: List<EztvItem> = emptyList()
)

/** EZTV returns season/episode/size_bytes as strings. */
@JsonClass(generateAdapter = true)
data class EztvItem(
    @Json(name = "hash") val hash: String? = null,
    @Json(name = "filename") val filename: String? = null,
    @Json(name = "title") val title: String? = null,
    @Json(name = "magnet_url") val magnetUrl: String? = null,
    @Json(name = "season") val season: String? = null,
    @Json(name = "episode") val episode: String? = null,
    @Json(name = "seeds") val seeds: Int? = null,
    @Json(name = "size_bytes") val sizeBytes: String? = null
)
