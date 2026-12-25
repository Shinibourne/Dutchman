package com.shinibourne.dutchman.data.settings

/**
 * "Preferred quality". It only changes the order of sources, never which are listed. [order] is best first: the choice,
 * then lower qualities from nearest to furthest, then higher ones. [AUTO] is the order used before the setting existed.
 */
enum class QualityPreference(val label: String, val order: List<String>) {
    AUTO("Auto", listOf("1080p", "2160p", "720p", "480p")),
    UHD("4K", listOf("2160p", "1080p", "720p", "480p")),
    FULL_HD("1080p", listOf("1080p", "720p", "480p", "2160p")),
    HD("720p", listOf("720p", "480p", "1080p", "2160p"));

    /** Sort key of [quality]; anything unknown goes last. */
    fun rank(quality: String): Int = order.indexOf(quality).let { if (it < 0) order.size else it }

    companion object {
        fun fromStored(value: String?): QualityPreference = entries.firstOrNull { it.name == value } ?: AUTO
    }
}

/** A language the viewer can ask for. [code] is ISO 639-1 and is what gets stored. */
enum class AppLanguage(val code: String, val label: String) {
    ENGLISH("en", "English"),
    SPANISH("es", "Spanish"),
    FRENCH("fr", "French"),
    GERMAN("de", "German"),
    ITALIAN("it", "Italian"),
    PORTUGUESE("pt", "Portuguese"),
    JAPANESE("ja", "Japanese"),
    KOREAN("ko", "Korean"),
    CHINESE("zh", "Chinese"),
    HINDI("hi", "Hindi"),
    ARABIC("ar", "Arabic"),
    RUSSIAN("ru", "Russian");

    companion object {
        fun fromCode(code: String?): AppLanguage? = entries.firstOrNull { it.code == code }
    }
}

sealed interface SubtitleChoice {
    data object Automatic : SubtitleChoice
    data object Off : SubtitleChoice
    data class Language(val language: AppLanguage) : SubtitleChoice

    val stored: String
        get() = when (this) {
            Automatic -> "auto"
            Off -> "off"
            is Language -> language.code
        }

    val label: String
        get() = when (this) {
            Automatic -> "Automatic"
            Off -> "Off"
            is Language -> language.label
        }

    companion object {
        fun fromStored(value: String?): SubtitleChoice = when (value) {
            Off.stored -> Off
            else -> AppLanguage.fromCode(value)?.let(::Language) ?: Automatic
        }

        val choices: List<SubtitleChoice> get() = listOf(Automatic, Off) + AppLanguage.entries.map(::Language)
    }
}

/** The two language settings as one value. [audio] null means "Original". */
data class LanguagePrefs(val audio: AppLanguage? = null, val subtitle: SubtitleChoice = SubtitleChoice.Automatic)
