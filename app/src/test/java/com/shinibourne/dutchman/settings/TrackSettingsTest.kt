package com.shinibourne.dutchman.settings

import com.shinibourne.dutchman.data.playback.GeneralTrackPolicy
import com.shinibourne.dutchman.data.playback.TrackMemory
import com.shinibourne.dutchman.data.settings.AppLanguage
import com.shinibourne.dutchman.data.settings.LanguagePrefs
import com.shinibourne.dutchman.data.settings.SubtitleChoice
import com.shinibourne.dutchman.ui.player.TrackInfo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackSettingsTest {
    private fun t(id: String, label: String, language: String?, forced: Boolean = false) =
        TrackInfo(id, label, language, false, forced)

    private val audio = listOf(t("ja", "Japanese", "jpn"), t("en", "English", "eng"), t("es", "Spanish", "spa"))
    private val text = listOf(t("en", "Full", "eng"), t("signs", "Signs & Songs", "spa"), t("es", "Spanish", "spa"))
    private val spanish = LanguagePrefs(AppLanguage.SPANISH, SubtitleChoice.Language(AppLanguage.SPANISH))

    private fun defaults(prefs: LanguagePrefs, anime: Boolean = false, asian: Boolean = false) =
        GeneralTrackPolicy.forTitle(anime, asian, if (anime || asian) "ja" else "en", "k", prefs)

    @After fun reset() = TrackMemory.clear()

    @Test fun settingsBeatTheTitleRules() {
        for ((anime, asian) in listOf(false to false, true to false, false to true)) {
            val d = defaults(spanish, anime, asian)
            assertEquals("es", d.audio(audio)?.id)
            assertEquals("es", d.subtitle(text, audio[2])?.id)
        }
    }

    @Test fun theViewersPickBeatsSettings() {
        TrackMemory.rememberAudio("k", audio[1])
        TrackMemory.rememberSubtitle("k", text[0])
        val d = defaults(spanish)
        assertEquals("en", d.audio(audio)?.id)
        assertEquals("en", d.subtitle(text, audio[1])?.id)
    }

    @Test fun missingLanguageFallsBackToTodaysRules() {
        val d = defaults(LanguagePrefs(AppLanguage.HINDI, SubtitleChoice.Language(AppLanguage.HINDI)), anime = true)
        assertEquals("ja", d.audio(audio)?.id)
        assertEquals("en", d.subtitle(text, audio[0])?.id)
    }

    @Test fun commentaryIsNeverPicked() {
        val tracks = listOf(t("c", "Spanish Commentary", "spa"), t("d", "Audio Description", "spa"))
        assertEquals("en", defaults(spanish).audio(tracks + audio[1])?.id)
    }

    @Test fun offAppliesToAnimeAndAHandPickStillCarries() {
        val off = LanguagePrefs(subtitle = SubtitleChoice.Off)
        val d = defaults(off, anime = true)
        assertNull(d.subtitle(text, audio[0]))
        assertTrue(d.subtitlesOffOtherwise)
        assertTrue(d.subtitlesOff)
        TrackMemory.rememberSubtitle("k", text[0])
        val next = defaults(off, anime = true)
        assertEquals("en", next.subtitle(text, audio[0])?.id)
    }

    @Test fun forcedOnlyWhenNothingElseExists() {
        val d = defaults(spanish)
        assertEquals("f", d.subtitle(listOf(t("f", "Spanish", "spa", forced = true)), audio[1])?.id)
        val both = listOf(t("f", "Spanish", "spa", forced = true), t("es", "Spanish", "spa"))
        assertEquals("es", d.subtitle(both, audio[1])?.id)
    }

    @Test fun defaultsAreUnchanged() {
        val english = audio[1]
        for ((anime, asian) in listOf(false to false, true to false, false to true)) {
            val before = GeneralTrackPolicy.forTitle(anime, asian, "ja", "k")
            val after = GeneralTrackPolicy.forTitle(anime, asian, "ja", "k", LanguagePrefs())
            assertEquals(before.audio(audio), after.audio(audio))
            assertEquals(before.subtitle(text, english), after.subtitle(text, english))
            assertEquals(before.subtitlesOffOtherwise, after.subtitlesOffOtherwise)
            assertEquals(false, after.subtitlesOff)
        }
    }

    @Test fun unknownStoredValuesFallBack() {
        assertNull(AppLanguage.fromCode("xx"))
        assertEquals(SubtitleChoice.Automatic, SubtitleChoice.fromStored("xx"))
        for (choice in SubtitleChoice.choices) assertEquals(choice, SubtitleChoice.fromStored(choice.stored))
    }
}
