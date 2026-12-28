package com.shinibourne.dutchman.data.playback

import com.shinibourne.dutchman.data.anime.AnimeTrackPolicy
import com.shinibourne.dutchman.data.settings.AppLanguage
import com.shinibourne.dutchman.data.settings.LanguagePrefs
import com.shinibourne.dutchman.data.settings.SubtitleChoice
import com.shinibourne.dutchman.ui.player.TrackInfo
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * What a player selects when a video opens. [subtitle] gets the audio track that ended up selected; when it returns
 * null and [subtitlesOffOtherwise] is set, subtitles are turned off instead of keeping the file's default track.
 */
class TrackDefaults(
    val audio: (List<TrackInfo>) -> TrackInfo?,
    val subtitle: (text: List<TrackInfo>, audio: TrackInfo?) -> TrackInfo?,
    val subtitlesOffOtherwise: Boolean,
    /** The viewer's setting is "Off", and no pick for this show overrides it. */
    val subtitlesOff: Boolean = false
)

/** Language matching for track codes and labels: "en", "eng" and "English" are the same language. */
object TrackLanguage {
    // ISO 639-2 (bibliographic and terminology) codes that MKV files use, to the 639-1 codes TMDB uses.
    private val THREE_TO_TWO = mapOf(
        "eng" to "en", "rus" to "ru", "jpn" to "ja", "spa" to "es", "fre" to "fr", "fra" to "fr", "ger" to "de",
        "deu" to "de", "ita" to "it", "por" to "pt", "kor" to "ko", "chi" to "zh", "zho" to "zh", "ukr" to "uk",
        "pol" to "pl", "tur" to "tr", "hin" to "hi", "ara" to "ar", "tha" to "th", "dut" to "nl", "nld" to "nl",
        "swe" to "sv", "nor" to "no", "dan" to "da", "fin" to "fi", "cze" to "cs", "ces" to "cs", "hun" to "hu",
        "gre" to "el", "ell" to "el", "heb" to "he", "vie" to "vi", "ind" to "id", "kaz" to "kk"
    )

    private fun tag(code: String?): String {
        val t = code.orEmpty().trim().lowercase().substringBefore('-').substringBefore('_')
        return THREE_TO_TWO[t] ?: t
    }

    private fun name(twoLetter: String): String? =
        Locale(twoLetter).getDisplayLanguage(Locale.ENGLISH).takeIf { it.isNotBlank() && !it.equals(twoLetter, true) }

    /** True when [track] is in [language] (a code like "en"/"eng"), by its code or, without one, by its label. */
    fun matches(track: TrackInfo, language: String?): Boolean {
        val wanted = tag(language).takeIf { it.isNotEmpty() && it !in setOf("und", "mul", "zxx") } ?: return false
        val have = tag(track.language)
        if (have.isNotEmpty() && have !in setOf("und", "mul", "zxx")) return have == wanted
        val wantedName = name(wanted) ?: return false
        return Regex("\\b${Regex.escape(wantedName)}\\b", RegexOption.IGNORE_CASE).containsMatchIn(track.label)
    }

    fun isEnglish(track: TrackInfo) = matches(track, "en")
}

/** The viewer's own picks, per show, for the rest of the session: the next episodes open with the same languages. */
object TrackMemory {
    /** [subtitleLanguage] null with [subtitlesOff] true: the viewer turned them off. */
    data class Choice(val audioLanguage: String?, val subtitleLanguage: String?, val subtitlesOff: Boolean)

    private val choices = ConcurrentHashMap<String, Choice>()

    fun get(showKey: String?): Choice? = showKey?.let { choices[it] }

    fun rememberAudio(showKey: String?, track: TrackInfo) {
        val key = showKey ?: return
        val language = track.language ?: return
        choices[key] = (choices[key] ?: Choice(null, null, false)).copy(audioLanguage = language)
    }

    fun rememberSubtitle(showKey: String?, track: TrackInfo?) {
        val key = showKey ?: return
        val old = choices[key] ?: Choice(null, null, false)
        choices[key] = if (track == null) {
            old.copy(subtitleLanguage = null, subtitlesOff = true)
        } else {
            old.copy(subtitleLanguage = track.language ?: return, subtitlesOff = false)
        }
    }

    internal fun clear() = choices.clear()
}

/**
 * Movies and shows that are neither anime nor Asian titles. Audio: the original language, else English, else the
 * file's default. Subtitles: off with English audio (English "forced" subtitles for foreign lines are kept), else the
 * English dialogue track, else off - never another market's subtitles just because the file marks them default.
 */
object GeneralTrackPolicy {
    private fun isExtra(t: TrackInfo): Boolean {
        val l = t.label.lowercase()
        return "commentary" in l || "description" in l || "descriptive" in l
    }

    private fun isForced(t: TrackInfo): Boolean {
        val l = t.label.lowercase()
        return "forced" in l || "sign" in l || "song" in l
    }

    fun audio(tracks: List<TrackInfo>, originalLanguage: String?): TrackInfo? {
        val candidates = tracks.filterNot(::isExtra)
        return candidates.firstOrNull { TrackLanguage.matches(it, originalLanguage) }
            ?: candidates.firstOrNull(TrackLanguage::isEnglish)
    }

    fun subtitle(text: List<TrackInfo>, audio: TrackInfo?): TrackInfo? {
        val english = text.filter(TrackLanguage::isEnglish)
        return if (audio != null && TrackLanguage.isEnglish(audio)) {
            english.firstOrNull(::isForced)
        } else {
            english.filterNot(::isForced).firstOrNull() ?: AnimeTrackPolicy.subtitle(text)
        }
    }

    /** [defaults] with the viewer's remembered picks for this show taking priority. */
    fun withMemory(defaults: TrackDefaults, choice: TrackMemory.Choice?): TrackDefaults {
        if (choice == null) return defaults
        return TrackDefaults(
            audio = { tracks ->
                choice.audioLanguage?.let { lang -> tracks.firstOrNull { TrackLanguage.matches(it, lang) } }
                    ?: defaults.audio(tracks)
            },
            subtitle = { text, audio ->
                when {
                    choice.subtitlesOff -> null
                    choice.subtitleLanguage != null ->
                        text.firstOrNull { TrackLanguage.matches(it, choice.subtitleLanguage) } ?: defaults.subtitle(text, audio)
                    else -> defaults.subtitle(text, audio)
                }
            },
            subtitlesOffOtherwise = defaults.subtitlesOffOtherwise || choice.subtitlesOff,
            subtitlesOff = choice.subtitlesOff || (defaults.subtitlesOff && choice.subtitleLanguage == null)
        )
    }

    private fun inLanguage(track: TrackInfo, language: AppLanguage): Boolean {
        if (TrackLanguage.matches(track, language.code)) return true
        if (language != AppLanguage.CHINESE) return false
        val tag = track.language.orEmpty().lowercase().substringBefore('-').substringBefore('_')
        return tag in setOf("cmn", "yue") || track.label.contains("mandarin", ignoreCase = true) ||
            track.label.contains("cantonese", ignoreCase = true)
    }

    /** The "Audio language" choice; null when the file has no ordinary track in it. */
    private fun chosenAudio(tracks: List<TrackInfo>, language: AppLanguage): TrackInfo? =
        tracks.filterNot(::isExtra).firstOrNull { inLanguage(it, language) }

    /** The full dialogue track in [language]; a signs/songs/forced one only when there is nothing else in it. */
    private fun chosenSubtitle(text: List<TrackInfo>, language: AppLanguage): TrackInfo? {
        val candidates = text.filterNot(::isExtra).filter { inLanguage(it, language) }
        fun saysDialogue(t: TrackInfo) = t.label.lowercase().let { "full" in it || "dialog" in it }
        val dialogue = candidates.filter { !it.forced && (saysDialogue(it) || !isForced(it)) }
        return dialogue.firstOrNull(::saysDialogue) ?: dialogue.firstOrNull() ?: candidates.firstOrNull()
    }

    /** [base] with the Settings choices taking priority over the rules for this kind of title. */
    fun withSettings(base: TrackDefaults, prefs: LanguagePrefs): TrackDefaults {
        if (prefs == LanguagePrefs()) return base
        val audioLanguage = prefs.audio
        val subtitle = prefs.subtitle
        return TrackDefaults(
            audio = { tracks -> audioLanguage?.let { chosenAudio(tracks, it) } ?: base.audio(tracks) },
            subtitle = { text, audio ->
                when (subtitle) {
                    SubtitleChoice.Automatic -> base.subtitle(text, audio)
                    SubtitleChoice.Off -> null
                    is SubtitleChoice.Language -> chosenSubtitle(text, subtitle.language) ?: base.subtitle(text, audio)
                }
            },
            subtitlesOffOtherwise = base.subtitlesOffOtherwise || subtitle == SubtitleChoice.Off,
            subtitlesOff = subtitle == SubtitleChoice.Off
        )
    }

    /** Priority: the viewer's pick for this show, then the Settings choice in [prefs], then the rules for the title. */
    fun forTitle(
        anime: Boolean,
        asian: Boolean,
        originalLanguage: String?,
        showKey: String?,
        prefs: LanguagePrefs = LanguagePrefs()
    ): TrackDefaults {
        val base = when {
            anime -> TrackDefaults(AnimeTrackPolicy::audio, { t, _ -> AnimeTrackPolicy.subtitle(t) }, false)
            asian -> TrackDefaults(
                { com.shinibourne.dutchman.data.asia.AsianTrackPolicy.audio(it, originalLanguage) },
                { t, _ -> AnimeTrackPolicy.subtitle(t) },
                false
            )
            else -> TrackDefaults({ audio(it, originalLanguage) }, ::subtitle, true)
        }
        return withMemory(withSettings(base, prefs), TrackMemory.get(showKey))
    }
}
