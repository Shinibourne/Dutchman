package com.shinibourne.dutchman.data.cast

/** UPnP `REL_TIME` values: `H+:MM:SS[.F+]`. */
object DlnaTime {
    /** Whole seconds, `hh:mm:ss` (hours grow past two digits). Negative values count as 0. */
    fun format(ms: Long): String {
        val total = (ms.coerceAtLeast(0L)) / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return "%02d:%02d:%02d".format(h, m, s)
    }

    /** Milliseconds, or null for null/blank/`NOT_IMPLEMENTED` and anything that isn't a time. */
    fun parse(text: String?): Long? {
        val value = text?.trim().orEmpty()
        if (value.isEmpty() || value.equals("NOT_IMPLEMENTED", ignoreCase = true)) return null
        val main = value.substringBefore('.')
        val fraction = value.substringAfter('.', "").takeWhile { it.isDigit() }
        val parts = main.split(':')
        if (parts.size != 3) return null
        val h = parts[0].toLongOrNull() ?: return null
        val m = parts[1].toLongOrNull() ?: return null
        val s = parts[2].toLongOrNull() ?: return null
        if (h < 0 || m !in 0..59 || s !in 0..59) return null
        val millis = if (fraction.isEmpty()) 0L else (fraction + "00").take(3).toLong()
        return ((h * 3600 + m * 60 + s) * 1000) + millis
    }
}
