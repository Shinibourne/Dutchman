package com.shinibourne.dutchman.data.debrid

import com.squareup.moshi.Moshi

/** A torrent in the TorBox account. */
data class TorBoxTorrent(
    val id: Long,
    val hash: String,
    val downloadFinished: Boolean,
    val downloadPresent: Boolean,
    val files: List<DebridFile>
) {
    val ready: Boolean get() = downloadFinished && downloadPresent
}

object TorBoxErrors {
    const val NOT_CACHED = "DOWNLOAD_NOT_CACHED"
    const val DUPLICATE = "DUPLICATE_ITEM"
    const val BAD_KEY_MESSAGE = "Check your TorBox key"
    private val AUTH = setOf("BAD_TOKEN", "NO_AUTH", "AUTH_ERROR")

    fun isAuth(code: String): Boolean = code in AUTH

    fun message(code: String, detail: String?): String =
        if (isAuth(code)) BAD_KEY_MESSAGE else detail?.takeIf { it.isNotBlank() } ?: "TorBox error ($code)"
}

/** Parsing of TorBox's `{ success, error, detail, data }` envelope and the payloads used here. */
object TorBoxResponses {
    private val adapter = Moshi.Builder().build().adapter(Any::class.java)

    /** The envelope's `data`; throws [DebridException] for an error envelope, a bad status or a non-JSON body. */
    fun data(httpStatus: Int, body: String): Any? {
        val envelope = runCatching { adapter.fromJson(body) as? Map<*, *> }.getOrNull()
        val code = envelope?.get("error") as? String
        if (envelope != null && code == null && envelope["success"] == true && httpStatus in 200..299) {
            return envelope["data"]
        }
        val errorCode = code ?: if (httpStatus == 401 || httpStatus == 403) "BAD_TOKEN" else "HTTP_$httpStatus"
        throw DebridException(errorCode, TorBoxErrors.message(errorCode, envelope?.get("detail") as? String), httpStatus)
    }

    /** `checkcached?format=object`: hash to files. Null or empty data means nothing is cached. */
    fun cached(data: Any?): Map<String, List<DebridFile>> =
        (data as? Map<*, *>).orEmpty().entries.mapNotNull { (hash, value) ->
            val item = value as? Map<*, *> ?: return@mapNotNull null
            hash.toString().lowercase() to files(item["files"])
        }.toMap()

    /** `createtorrent`: the torrent id, or null when the answer carries none. */
    fun createdId(data: Any?): Long? = ((data as? Map<*, *>)?.get("torrent_id") as? Number)?.toLong()

    /** `mylist`: one object (with `id`) or an array. */
    fun torrents(data: Any?): List<TorBoxTorrent> {
        val items = if (data is List<*>) data else listOf(data)
        return items.mapNotNull { value ->
            val item = value as? Map<*, *> ?: return@mapNotNull null
            TorBoxTorrent(
                id = (item["id"] as? Number)?.toLong() ?: return@mapNotNull null,
                hash = (item["hash"] as? String).orEmpty().lowercase(),
                downloadFinished = item["download_finished"] == true,
                downloadPresent = item["download_present"] == true,
                files = files(item["files"])
            )
        }
    }

    fun link(data: Any?): String =
        (data as? String)?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
            ?: throw DebridException("NO_LINK", "TorBox returned no link")

    fun account(data: Any?): DebridAccount {
        val user = data as? Map<*, *> ?: throw DebridException("NO_DATA", "TorBox returned no account")
        val plan = when (val number = (user["plan"] as? Number)?.toInt()) {
            0 -> "Free"
            1 -> "Essential"
            2 -> "Pro"
            3 -> "Standard"
            else -> "Plan ${number ?: "?"}"
        }
        return DebridAccount(plan, user["premium_expires_at"] as? String, user["email"] as? String)
    }

    private fun files(value: Any?): List<DebridFile> = (value as? List<*>).orEmpty().mapNotNull { element ->
        val file = element as? Map<*, *> ?: return@mapNotNull null
        val name = (file["name"] as? String).orEmpty()
        val shortName = (file["short_name"] as? String) ?: name.substringAfterLast('/')
        DebridFile((file["id"] as? Number)?.toInt(), name, shortName, (file["size"] as? Number)?.toLong() ?: 0L)
    }
}
