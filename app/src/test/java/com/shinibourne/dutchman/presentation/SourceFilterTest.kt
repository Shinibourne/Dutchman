package com.shinibourne.dutchman.presentation

import com.shinibourne.dutchman.data.addon.TorrentOption
import com.shinibourne.dutchman.presentation.state.SourceFilter
import com.shinibourne.dutchman.presentation.state.SourceItem
import com.shinibourne.dutchman.presentation.state.SourceItems
import org.junit.Assert.assertEquals
import org.junit.Test

class SourceFilterTest {
    private fun item(hash: String, quality: String, vararg chips: String) = SourceItem(
        option = TorrentOption(
            infoHash = hash,
            fileIdx = null,
            quality = quality,
            sizeBytes = null,
            seeders = 1,
            label = hash,
            source = null,
            trackers = emptyList(),
            addonBaseUrl = ""
        ),
        playable = true,
        headline = "",
        chips = chips.toList()
    )

    private val items = listOf(
        item("a", "1080p", SourceItems.FAST_START_CHIP),
        item("b", "2160p", "4K", "Eng subs"),
        item("c", "720p", "Eng subs", SourceItems.SLOW_START_CHIP),
        item("d", "1080p")
    )

    private fun hashes(filter: SourceFilter) = filter.apply(items).map { it.option.infoHash }

    @Test fun eachChipKeepsItsMatchesInOrder() {
        assertEquals(listOf("a", "b", "c", "d"), hashes(SourceFilter.ALL))
        assertEquals(listOf("a", "d"), hashes(SourceFilter.FULL_HD))
        assertEquals(listOf("b"), hashes(SourceFilter.UHD))
        assertEquals(listOf("a"), hashes(SourceFilter.FAST_START))
        assertEquals(listOf("b", "c"), hashes(SourceFilter.ENG_SUBS))
    }

    @Test fun chipLabels() {
        assertEquals(listOf("All", "1080p", "4K", "Fast start", "Eng subs", "Instant"), SourceFilter.entries.map { it.label })
    }
}
