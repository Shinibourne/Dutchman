package com.shinibourne.dutchman.player

import com.shinibourne.dutchman.data.playback.GeneralTrackPolicy
import com.shinibourne.dutchman.data.settings.LanguagePrefs
import com.shinibourne.dutchman.data.settings.SubtitleChoice
import com.shinibourne.dutchman.ui.player.TrackDefaultsApplier
import com.shinibourne.dutchman.ui.player.TrackDefaultsApplier.Change
import com.shinibourne.dutchman.ui.player.TrackInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackDefaultsApplierTest {
    private fun t(id: String, label: String, language: String, selected: Boolean = false) =
        TrackInfo(id, label, language, selected)

    private val audio = listOf(t("1", "Italiano", "it"), t("2", "Español", "es", true), t("3", "English", "en"))
    private val arabic = t("4", "Arabic", "ar")
    private val english = t("5", "English", "en")

    private fun applier(prefs: LanguagePrefs = LanguagePrefs()) = TrackDefaultsApplier(
        GeneralTrackPolicy.forTitle(anime = false, asian = false, originalLanguage = "es", showKey = null, prefs = prefs)
    )

    @Test fun subtitlesListedLateAreStillPicked() {
        val a = applier()
        assertNull(a.next(audio, emptyList(), 0))
        assertNull(a.next(audio, listOf(arabic), 250))
        assertEquals(Change(null, true, "5"), a.next(audio, listOf(arabic, english), 500))
        assertNull(a.next(audio, listOf(arabic, english.copy(selected = true)), 1_200))
    }

    @Test fun retriesASwitchThatDidNotHappenButNotForever() {
        val a = applier()
        val text = listOf(english)
        assertEquals("5", a.next(audio, text, 0)?.subtitleId)
        assertNull(a.next(audio, text, 100))
        assertEquals("5", a.next(audio, text, 600)?.subtitleId)
        assertEquals("5", a.next(audio, text, 1_200)?.subtitleId)
        assertNull(a.next(audio, text, 1_800))
    }

    @Test fun theViewersPickIsNeverOverridden() {
        val a = applier()
        a.stop()
        assertNull(a.next(audio, listOf(english), 0))
    }

    @Test fun stopsAfterTheWindow() {
        val a = applier()
        assertNull(a.next(audio, listOf(arabic), 0))
        assertNull(a.next(audio, listOf(arabic, english), TrackDefaultsApplier.WINDOW_MS + 1))
        assertTrue(a.done)
    }

    @Test fun offIsAppliedOnceEvenWhenNothingIsReportedSelected() {
        val a = applier(LanguagePrefs(subtitle = SubtitleChoice.Off))
        assertEquals(Change(null, true, null), a.next(audio, listOf(english), 0))
        assertNull(a.next(audio, listOf(english), 600))
        assertEquals(Change(null, true, null), a.next(audio, listOf(english.copy(selected = true)), 1_200))
    }
}
