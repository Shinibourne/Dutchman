package com.shinibourne.dutchman

import com.shinibourne.dutchman.data.addon.LanguageHints
import com.shinibourne.dutchman.ui.player.BackendKind
import com.shinibourne.dutchman.ui.player.BackendMemory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguageHintsTest {
    @Test
    fun russianOnlyReleasesAreForeign() {
        assertTrue(LanguageHints.isForeignOnly("[KP] Attack on Titan - 03 [1080p]"))
        assertTrue(LanguageHints.isForeignOnly("Атака титанов / Shingeki no Kyojin [TV-1] [AniLibria]"))
        assertTrue(LanguageHints.isForeignOnly("Movie.2020.1080p.WEB-DL\n👤 120 💾 2 GB\n🇷🇺"))
        assertTrue(LanguageHints.isForeignOnly("Movie 2020 1080p Latino Castellano"))
    }

    @Test
    fun anythingWithEnglishStays() {
        assertFalse(LanguageHints.isForeignOnly("Movie.2020.1080p\n🇬🇧 / 🇷🇺"))
        assertFalse(LanguageHints.isForeignOnly("Shingeki no Kyojin S01 [Dual Audio] RUS ENG"))
        assertFalse(LanguageHints.isForeignOnly("[Erai-raws] Shingeki no Kyojin - 04 [1080p][Multiple Subtitle]"))
    }

    @Test
    fun plainAndJapaneseReleasesAreNotForeign() {
        assertFalse(LanguageHints.isForeignOnly("[SubsPlease] Shingeki no Kyojin - 04 (1080p)"))
        assertFalse(LanguageHints.isForeignOnly("Adventure.Time.S05E28.1080p.BluRay.x265"))
        assertFalse(LanguageHints.isForeignOnly("Movie 2020 🇯🇵"))
        assertFalse(LanguageHints.isForeignOnly("Russian Doll S01 1080p"))
        assertFalse(LanguageHints.isForeignOnly(""))
    }

    @Test
    fun exoDecodeFailureSendsTheWholeTorrentToVlc() {
        val memory = BackendMemory()
        assertNull(memory.get("ABC", 3))
        memory.recordExoCantDecode("ABC")
        assertEquals(BackendKind.VLC, memory.get("abc", 4))
        assertEquals(BackendKind.VLC, memory.get("ABC", null))
        memory.record("abc", 5, BackendKind.EXO)
        assertEquals(BackendKind.EXO, memory.get("ABC", 5))
    }
}
