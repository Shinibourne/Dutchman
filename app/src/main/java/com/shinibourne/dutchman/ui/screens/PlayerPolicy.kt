package com.shinibourne.dutchman.ui.screens

import com.shinibourne.dutchman.ui.player.BufferingState

/** Pure player decisions, kept out of the composable so they can be unit-tested. */
object PlayerPolicy {
    private val ENGLISH = setOf("en", "eng")
    private val UNKNOWN = setOf("", "und", "mul", "zxx")

    /** The "Buffering X%" overlay follows the backend's state; the torrent engine's STALLED state is for logs. */
    fun showBuffering(state: BufferingState, blockedByError: Boolean, resumePromptOpen: Boolean): Boolean =
        state == BufferingState.BUFFERING && !blockedByError && !resumePromptOpen

    /** "12 peers · 850 KB/s", shown under the buffering percentage. */
    fun transferSummary(peers: Int, downloadBytesPerSec: Long): String =
        "$peers ${if (peers == 1) "peer" else "peers"} · ${formatRate(downloadBytesPerSec)}"

    fun debridSummary(service: String, downloadBytesPerSec: Long): String =
        "⚡ $service · ${formatRate(downloadBytesPerSec)}"

    internal fun formatRate(bytesPerSec: Long): String = when {
        bytesPerSec >= 1_048_576 -> "%.1f MB/s".format(bytesPerSec / 1_048_576.0)
        else -> "%d KB/s".format(bytesPerSec / 1024)
    }

    private fun primaryTag(language: String?): String =
        language.orEmpty().trim().lowercase().substringBefore('-').substringBefore('_')

    fun isEnglish(language: String?): Boolean = primaryTag(language) in ENGLISH

    /** True only for a known, non-English audio language; unlabeled audio leaves subtitles off. */
    fun shouldDefaultToEnglishSubs(audioLanguage: String?): Boolean {
        val tag = primaryTag(audioLanguage)
        return tag !in UNKNOWN && tag !in ENGLISH
    }
}

/**
 * "This source is slow": buffering has lasted more than [SLOW_AFTER_MS] while the download rate is below
 * [RATE_FACTOR] times the file's estimated bitrate. Applies to the initial buffering and to any later buffering
 * period (each period is judged on its own).
 */
object SlowSourcePolicy {
    const val SLOW_AFTER_MS = 20_000L
    const val RATE_FACTOR = 2L

    fun isSlow(bufferingForMs: Long, downloadBytesPerSec: Long, estimatedBytesPerSec: Long): Boolean =
        bufferingForMs > SLOW_AFTER_MS && downloadBytesPerSec < RATE_FACTOR * estimatedBytesPerSec
}
