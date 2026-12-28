package com.shinibourne.dutchman.ui.player

import java.util.Locale

enum class BufferingState { IDLE, BUFFERING, READY, ENDED }

enum class FailureReason { DECODER, FORMAT, OTHER }

enum class AspectMode { FIT, FILL, ZOOM }

data class PlaybackFailure(val reason: FailureReason, val message: String?)

/** One audio or subtitle track. [id] is opaque and only meaningful to the backend that produced it. */
data class TrackInfo(
    val id: String,
    val label: String,
    val language: String?,
    val selected: Boolean,
    /** The file flags it as forced (only ExoPlayer reports this; otherwise the label has to say so). */
    val forced: Boolean = false
)

/** Pure helpers for track labels and language codes. */
object TrackLabels {
    private val UNKNOWN = setOf("", "und", "mul", "zxx")

    private val languageByName: Map<String, String> by lazy {
        Locale.getISOLanguages().associateBy { Locale(it).getDisplayLanguage(Locale.ENGLISH).lowercase() }
    }

    /** Normalised language code, or null for blank/undetermined. */
    fun cleanLanguage(code: String?): String? =
        code?.trim()?.takeIf { it.lowercase() !in UNKNOWN }

    fun displayLanguage(code: String?): String? {
        val tag = cleanLanguage(code)?.lowercase()?.substringBefore('-')?.substringBefore('_') ?: return null
        val name = Locale(tag).getDisplayLanguage(Locale.ENGLISH)
        return name.takeIf { it.isNotBlank() } ?: tag
    }

    /** The engine's own label if it has one, else the language name, else "Track n". */
    fun label(name: String?, language: String?, index: Int): String =
        name?.trim()?.takeIf { it.isNotEmpty() } ?: displayLanguage(language) ?: "Track ${index + 1}"

    /**
     * VLC track names look like "Track 1 - [English]". Returns a language code for the bracketed part, or null.
     */
    fun languageFromVlcName(name: String?): String? {
        val inside = name?.let { Regex("\\[([^\\]]+)]\\s*$").find(it.trim())?.groupValues?.get(1) }?.trim()
            ?: return null
        if (inside.isEmpty()) return null
        languageByName[inside.lowercase()]?.let { return it }
        return inside.takeIf { it.length in 2..3 && it.all(Char::isLetter) }?.lowercase()
    }
}
