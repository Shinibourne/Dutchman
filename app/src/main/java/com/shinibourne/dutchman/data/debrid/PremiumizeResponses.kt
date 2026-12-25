package com.shinibourne.dutchman.data.debrid

import com.squareup.moshi.Moshi
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** One entry of `transfer/directdl`'s `content`. [link] is private: never log it. */
data class PremiumizeItem(val path: String, val size: Long, val link: String) {
    override fun toString(): String = "PremiumizeItem(size=$size)"
}

object PremiumizeErrors {
    const val AUTH = "AUTH_ERROR"
    const val SERVER = "SERVER_ERROR"
    const val BAD_KEY_MESSAGE = "Check your Premiumize key"
}

/** Parsing of Premiumize's `{ status, message, code, ... }` envelope and the payloads used here. */
object PremiumizeResponses {
    private val adapter = Moshi.Builder().build().adapter(Any::class.java)

    /**
     * The whole envelope on success. Business errors come back with HTTP 200, so auth and rate limits are told apart
     * by `code` (and, for auth, the message), mapped to what [RetryPolicy] understands.
     */
    fun body(httpStatus: Int, text: String): Map<*, *> {
        val envelope = runCatching { adapter.fromJson(text) as? Map<*, *> }.getOrNull()
        if (envelope != null && envelope["status"] == "success" && httpStatus in 200..299) return envelope

        val code = envelope?.get("code") as? String
        val message = (envelope?.get("message") as? String)?.takeIf { it.isNotBlank() }
        val auth = httpStatus == 401 || httpStatus == 403 || code == "authentication_failed" ||
            message?.contains("not logged in", ignoreCase = true) == true
        throw when {
            auth -> DebridException(PremiumizeErrors.AUTH, PremiumizeErrors.BAD_KEY_MESSAGE, httpStatus)
            httpStatus == 429 || code == "rate_limit_reached" ->
                DebridException("RATE_LIMIT", message ?: "Too many requests to Premiumize", 429)
            httpStatus >= 500 ->
                DebridException(PremiumizeErrors.SERVER, message ?: "Premiumize error (HTTP $httpStatus)", httpStatus)
            else -> (code ?: "HTTP_$httpStatus").let {
                DebridException(it, message ?: "Premiumize error ($it)", httpStatus)
            }
        }
    }

    /** `cache/check`: for each of [hashes], in order, whether it is cached. Only the cached ones are returned. */
    fun cached(body: Map<*, *>, hashes: List<String>): List<String> {
        val response = body["response"] as? List<*> ?: return emptyList()
        return hashes.filterIndexed { index, _ -> response.getOrNull(index) == true }
    }

    /** `transfer/directdl`: the files. `stream_link` (transcoded) is deliberately ignored. */
    fun content(body: Map<*, *>): List<PremiumizeItem> = (body["content"] as? List<*>).orEmpty().mapNotNull { element ->
        val item = element as? Map<*, *> ?: return@mapNotNull null
        val path = item["path"] as? String ?: return@mapNotNull null
        val link = (item["link"] as? String)?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
            ?: return@mapNotNull null
        PremiumizeItem(path, number(item["size"]) ?: 0L, link)
    }

    /** `account/info`. `premium_until` is null for a free account. */
    fun account(body: Map<*, *>, nowMs: Long = System.currentTimeMillis()): DebridAccount {
        val until = number(body["premium_until"])?.times(1000)?.takeIf { it > nowMs }
        val date = until?.let {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date(it))
        }
        val used = (body["limit_used"] as? Number)?.toDouble()
        return DebridAccount(
            plan = if (until != null) "Premium" else "Free",
            expiresAt = date,
            email = null,
            usage = used?.let { "${Math.round(it * 100)}% of fair use used" }
        )
    }

    /** The docs' examples give sizes both as numbers and as strings. */
    private fun number(value: Any?): Long? = when (value) {
        is Number -> value.toLong()
        is String -> value.toLongOrNull()
        else -> null
    }
}
