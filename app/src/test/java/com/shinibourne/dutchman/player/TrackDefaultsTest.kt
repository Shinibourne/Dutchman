package com.shinibourne.dutchman.player

import com.shinibourne.dutchman.data.playback.GeneralTrackPolicy
import com.shinibourne.dutchman.data.playback.TrackLanguage
import com.shinibourne.dutchman.data.playback.TrackMemory
import com.shinibourne.dutchman.ui.player.TrackInfo
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackDefaultsTest {
    private fun t(id: String, label: String, language: String?, selected: Boolean = false) =
        TrackInfo(id, label, language, selected)

    // Adventure Time from the RU pack: Russian first and default, English second.
    private val audio = listOf(t("a1", "Track 1 - [Russian]", "rus", true), t("a2", "Track 2 - [English]", "eng"))
    private val text = listOf(t("s1", "Track 1 - [Russian]", "rus", true), t("s2", "Forced [English]", "eng"))

    @After fun reset() = TrackMemory.clear()

    @Test fun languagesMatchAcrossCodeStylesAndLabels() {
        assertTrue(TrackLanguage.matches(t("x", "", "eng"), "en"))
        assertTrue(TrackLanguage.matches(t("x", "Track 2 - [English]", null), "en"))
        assertFalse(TrackLanguage.matches(t("x", "", "rus"), "en"))
        assertFalse(TrackLanguage.matches(t("x", "", null), null))
    }

    @Test fun originalLanguageAudioWinsOverTheFileDefault() {
        assertEquals("a2", GeneralTrackPolicy.audio(audio, "en")?.id)
    }

    @Test fun englishIsTheFallbackForOtherOriginals() {
        val french = listOf(t("a1", "", "rus", true), t("a2", "", "eng"))
        assertEquals("a2", GeneralTrackPolicy.audio(french, "fr")?.id)
        assertNull(GeneralTrackPolicy.audio(listOf(t("a1", "", "rus")), "fr"))
    }

    @Test fun commentaryIsNeverPicked() {
        val tracks = listOf(t("a1", "English Commentary", "eng"), t("a2", "English", "eng"))
        assertEquals("a2", GeneralTrackPolicy.audio(tracks, "en")?.id)
    }

    @Test fun englishAudioTurnsForeignSubtitlesOffButKeepsForcedEnglish() {
        val english = audio[1]
        assertEquals("s2", GeneralTrackPolicy.subtitle(text, english)?.id)
        assertNull(GeneralTrackPolicy.subtitle(listOf(t("s1", "", "rus")), english))
    }

    @Test fun foreignAudioGetsEnglishDialogueSubtitles() {
        val subs = listOf(t("s1", "", "rus"), t("s2", "Forced", "eng"), t("s3", "Full", "eng"))
        assertEquals("s3", GeneralTrackPolicy.subtitle(subs, t("a", "", "fra"))?.id)
    }

    @Test fun generalTitlesTurnSubtitlesOffWhenNothingFits() {
        val d = GeneralTrackPolicy.forTitle(anime = false, asian = false, originalLanguage = "en", showKey = "tmdb:1")
        assertTrue(d.subtitlesOffOtherwise)
        val anime = GeneralTrackPolicy.forTitle(anime = true, asian = false, originalLanguage = "ja", showKey = "anilist:1")
        assertFalse(anime.subtitlesOffOtherwise)
    }

    @Test fun theViewersPicksCarryToTheNextEpisode() {
        TrackMemory.rememberAudio("tmdb:1", t("a1", "", "rus"))
        TrackMemory.rememberSubtitle("tmdb:1", t("s1", "", "rus"))
        val d = GeneralTrackPolicy.forTitle(anime = false, asian = false, originalLanguage = "en", showKey = "tmdb:1")
        assertEquals("a1", d.audio(audio)?.id)
        assertEquals("s1", d.subtitle(text, audio[0])?.id)

        TrackMemory.rememberSubtitle("tmdb:1", null)
        val off = GeneralTrackPolicy.forTitle(anime = false, asian = false, originalLanguage = "en", showKey = "tmdb:1")
        assertNull(off.subtitle(text, audio[0]))
        assertTrue(off.subtitlesOffOtherwise)
    }
}
