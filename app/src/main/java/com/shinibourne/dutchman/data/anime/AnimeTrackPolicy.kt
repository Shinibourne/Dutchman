package com.shinibourne.dutchman.data.anime

import com.shinibourne.dutchman.ui.player.TrackInfo

/** Default tracks for anime: Japanese audio, English dialogue subtitles. */
object AnimeTrackPolicy {
    private fun tag(language: String?) = language.orEmpty().lowercase().substringBefore('-').substringBefore('_')

    private fun isJapanese(t: TrackInfo) =
        tag(t.language) in setOf("ja", "jpn") || t.label.contains("japanese", ignoreCase = true)

    private fun isEnglish(t: TrackInfo) =
        tag(t.language) in setOf("en", "eng") || t.label.contains("english", ignoreCase = true)

    fun audio(tracks: List<TrackInfo>): TrackInfo? =
        tracks.firstOrNull { isJapanese(it) && !it.label.contains("commentary", ignoreCase = true) }

    fun subtitle(tracks: List<TrackInfo>): TrackInfo? =
        tracks.filter(::isEnglish).maxByOrNull { score(it.label) }

    private fun score(label: String): Int {
        val l = label.lowercase()
        return when {
            "full" in l || "dialog" in l -> 2
            "sign" in l || "song" in l || "forced" in l -> -2
            else -> 0
        }
    }

    fun isAss(mimeType: String?, codecs: String?): Boolean =
        listOf(mimeType, codecs).any { it == "text/x-ssa" || it == "text/x-ass" }
}
