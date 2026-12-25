package com.shinibourne.dutchman.data.addon

/**
 * Spots releases dubbed or subtitled only for another market (Russian, Ukrainian, Italian, Spanish, ...), so the
 * source list can show them after the ones with English audio or subtitles. Japanese, Korean and Chinese markers
 * are never counted: for anime and Asian dramas they are the original language.
 */
object LanguageHints {
    // Torrentio lists languages as flags.
    private val foreignFlags = listOf(
        "🇷🇺", "🇺🇦", "🇰🇿", "🇧🇾", "🇵🇱", "🇮🇹", "🇪🇸", "🇫🇷", "🇩🇪", "🇵🇹", "🇧🇷", "🇲🇽", "🇹🇷", "🇭🇺", "🇨🇿",
        "🇳🇱", "🇬🇷", "🇷🇴", "🇧🇬", "🇮🇳", "🇻🇳", "🇮🇩", "🇹🇭", "🇸🇦", "🇮🇱", "🇮🇷"
    )
    private val englishFlags = listOf("🇬🇧", "🇺🇸", "🇨🇦", "🇦🇺")

    private val foreignTag = Regex(
        "(?i)(?<![a-z])(rus|ukr|ita|ger|spa|fre|pol|tur|hin|vostfr|vff|truefrench|latino|castellano|dublado|legendado|" +
            "subita|anilibria|anidub|shiza|animevost|sovetromantica|jam club|dream ?cast|kp)(?![a-z])"
    )
    private val englishTag = Regex(
        "(?i)(?<![a-z])(eng|english|dual[ ._-]?audio|multi[ ._-]?subs?|subsplease|erai[ ._-]?raws|horriblesubs|" +
            "judas|ember|asw|tsundere|commie|gjm|kametsu)(?![a-z])"
    )
    private val cyrillic = Regex("[\\u0400-\\u04FF]")

    /** True when [text] names another market's language and nothing English. */
    fun isForeignOnly(text: String): Boolean {
        if (text.isBlank()) return false
        val english = englishFlags.any { it in text } || englishTag.containsMatchIn(text)
        if (english) return false
        return foreignFlags.any { it in text } || foreignTag.containsMatchIn(text) || cyrillic.containsMatchIn(text)
    }
}
