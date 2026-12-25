package com.shinibourne.dutchman.data.asia

import com.shinibourne.dutchman.ui.player.TrackInfo

/** Default audio for Asian titles: the original language. Subtitles follow the anime rules (English dialogue). */
object AsianTrackPolicy {
    /** TMDB `original_language` to the codes and names a track may carry, best first. */
    private fun wanted(language: String): List<Pair<Set<String>, List<String>>> {
        val cantonese = setOf("yue") to listOf("cantonese")
        val mandarin = setOf("zh", "zho", "chi", "cmn") to listOf("mandarin", "chinese")
        return when (language) {
            "ja" -> listOf(setOf("ja", "jpn") to listOf("japanese"))
            "ko" -> listOf(setOf("ko", "kor") to listOf("korean"))
            "th" -> listOf(setOf("th", "tha") to listOf("thai"))
            "zh" -> listOf(mandarin, cantonese)
            // TMDB's code for Cantonese.
            "cn" -> listOf(cantonese, mandarin)
            else -> listOf(setOf(language) to emptyList())
        }
    }

    fun audio(tracks: List<TrackInfo>, originalLanguage: String?): TrackInfo? {
        val language = originalLanguage?.lowercase() ?: return null
        val candidates = tracks.filterNot { it.label.contains("commentary", ignoreCase = true) }
        return wanted(language).firstNotNullOfOrNull { (codes, names) ->
            candidates.firstOrNull { t ->
                t.language.orEmpty().lowercase().substringBefore('-').substringBefore('_') in codes
            } ?: candidates.firstOrNull { t -> names.any { t.label.contains(it, ignoreCase = true) } }
        }
    }
}
