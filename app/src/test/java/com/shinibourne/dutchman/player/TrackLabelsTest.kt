package com.shinibourne.dutchman.player

import com.shinibourne.dutchman.ui.player.TrackLabels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrackLabelsTest {
    @Test
    fun usesEngineLabelFirst() {
        assertEquals("Commentary", TrackLabels.label("Commentary", "en", 0))
    }

    @Test
    fun fallsBackToLanguageThenIndex() {
        assertEquals("English", TrackLabels.label(null, "en", 0))
        assertEquals("Track 3", TrackLabels.label("  ", "und", 2))
        assertEquals("Track 1", TrackLabels.label(null, null, 0))
    }

    @Test
    fun cleanLanguageDropsUndetermined() {
        assertNull(TrackLabels.cleanLanguage(null))
        assertNull(TrackLabels.cleanLanguage(""))
        assertNull(TrackLabels.cleanLanguage("und"))
        assertEquals("eng", TrackLabels.cleanLanguage(" eng "))
    }

    @Test
    fun readsLanguageFromVlcTrackNames() {
        assertEquals("en", TrackLabels.languageFromVlcName("Track 1 - [English]"))
        assertEquals("ja", TrackLabels.languageFromVlcName("Track 2 - [Japanese]"))
        assertEquals("eng", TrackLabels.languageFromVlcName("Track 3 - [eng]"))
        assertNull(TrackLabels.languageFromVlcName("Track 4"))
        assertNull(TrackLabels.languageFromVlcName(null))
    }
}
