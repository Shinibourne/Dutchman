package com.shinibourne.dutchman.debrid

import com.shinibourne.dutchman.data.anime.NekoBtSource
import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.presentation.state.SourceFilter
import com.shinibourne.dutchman.presentation.state.SourceItem
import com.shinibourne.dutchman.presentation.state.SourceItems
import com.shinibourne.dutchman.ui.screens.PlayerPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class DebridSortTest {
    private fun item(hash: String, playable: Boolean = true, vararg chips: String) = SourceItem(
        TorrentOption(hash, null, "1080p", null, 1, hash, null, emptyList(), ""), playable, "", chips.toList()
    )

    @Test fun cachedSortFirstAfterPlayability() {
        val items = listOf(item("a"), item("b", true, SourceItems.NO_PEERS_CHIP), item("c", false), item("d", false))
        val sorted = SourceItems.withDebrid(items, setOf("b" to null, "d" to null))
        assertEquals(listOf("b", "a", "d", "c"), sorted.map { it.option.infoHash })
        assertEquals(emptyList<String>(), sorted.first().chips)
    }

    @Test fun instantChipOnlyWithACachedRow() {
        val items = listOf(item("a"))
        assertFalse(SourceFilter.INSTANT in SourceFilter.available(items))
        val cached = SourceItems.withDebrid(items, setOf("a" to null))
        assertEquals(cached, SourceFilter.INSTANT.apply(cached))
        assertEquals(SourceFilter.entries - SourceFilter.ENG_SUBS, SourceFilter.available(cached))
    }

    @Test fun engSubsChipOnlyWhenASourceSaysSo() {
        val items = listOf(item("a"), item("b", true, NekoBtSource.ENGLISH_SUBS_CHIP))
        assertFalse(SourceFilter.ENG_SUBS in SourceFilter.available(items.take(1)))
        assertEquals(SourceFilter.entries - SourceFilter.INSTANT, SourceFilter.available(items))
    }

    @Test fun pill() {
        assertEquals("⚡ TorBox · 12.4 MB/s", PlayerPolicy.debridSummary("TorBox", 13_002_342))
        assertEquals("⚡ Premiumize · 12.4 MB/s", PlayerPolicy.debridSummary("Premiumize", 13_002_342))
    }
}
