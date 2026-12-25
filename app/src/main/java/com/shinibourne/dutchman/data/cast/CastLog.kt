package com.shinibourne.dutchman.data.cast

import android.util.Log
import java.net.URI

/** Everything the cast code logs goes under tag "Cast". URLs are never logged whole (they hold the stream token). */
internal object CastLog {
    const val TAG = "Cast"

    fun i(message: String) {
        Log.i(TAG, message)
    }

    fun d(message: String) {
        Log.d(TAG, message)
    }

    fun w(message: String, error: Throwable? = null) {
        Log.w(TAG, message, error)
    }

    /** `host` of a URL, or "?" when it has none. */
    fun host(url: String): String = try {
        URI(url).host ?: "?"
    } catch (_: Exception) {
        "?"
    }
}
