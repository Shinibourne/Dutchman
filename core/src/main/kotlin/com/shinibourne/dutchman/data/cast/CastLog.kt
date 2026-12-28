package com.shinibourne.dutchman.data.cast

import com.shinibourne.dutchman.data.logs.AppLog
import java.net.URI

/** Everything the cast code logs goes under tag "Cast". URLs are never logged whole (they hold the stream token). */
object CastLog {
    const val TAG = "Cast"

    fun i(message: String) {
        AppLog.i(TAG, message)
    }

    fun d(message: String) {
        AppLog.d(TAG, message)
    }

    fun w(message: String, error: Throwable? = null) {
        AppLog.w(TAG, message, error)
    }

    /** `host` of a URL, or "?" when it has none. */
    fun host(url: String): String = try {
        URI(url).host ?: "?"
    } catch (_: Exception) {
        "?"
    }
}
