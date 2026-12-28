package com.shinibourne.dutchman.data.torrent

/** Result of parsing an HTTP `Range` header against a resource of known length. */
sealed interface RangeResult {
    /** No usable Range header: serve the whole resource with 200. */
    data object None : RangeResult

    /** Syntactically valid but outside the resource: respond 416. */
    data object Unsatisfiable : RangeResult

    /** Inclusive byte range, already clamped to the resource. */
    data class Satisfiable(val start: Long, val end: Long) : RangeResult {
        val length: Long get() = end - start + 1
    }
}

object RangeParser {
    /**
     * Parses a single `bytes=` range (RFC 7233). Supports `a-b`, `a-` and `-n`.
     * Only the first range of a multi-range request is honoured.
     * Malformed or non-`bytes` headers are ignored ([RangeResult.None]).
     */
    fun parse(header: String?, length: Long): RangeResult {
        if (header.isNullOrBlank()) return RangeResult.None
        val trimmed = header.trim()
        if (!trimmed.regionMatches(0, "bytes=", 0, 6, ignoreCase = true)) return RangeResult.None
        val spec = trimmed.substring(6).substringBefore(',').trim()
        val dash = spec.indexOf('-')
        if (dash < 0) return RangeResult.None
        val first = spec.substring(0, dash).trim()
        val last = spec.substring(dash + 1).trim()

        if (first.isEmpty()) {
            // Suffix range: last N bytes.
            val n = last.toLongOrNull()?.takeIf { it >= 0 && last.all(Char::isDigit) } ?: return RangeResult.None
            if (n == 0L || length <= 0L) return RangeResult.Unsatisfiable
            return RangeResult.Satisfiable(maxOf(0L, length - n), length - 1)
        }

        if (!first.all(Char::isDigit)) return RangeResult.None
        val start = first.toLongOrNull() ?: return RangeResult.None
        val endRaw: Long? = if (last.isEmpty()) {
            null
        } else {
            if (!last.all(Char::isDigit)) return RangeResult.None
            last.toLongOrNull() ?: return RangeResult.None
        }
        if (endRaw != null && endRaw < start) return RangeResult.None
        if (start >= length) return RangeResult.Unsatisfiable
        val end = if (endRaw == null) length - 1 else minOf(endRaw, length - 1)
        return RangeResult.Satisfiable(start, end)
    }
}
