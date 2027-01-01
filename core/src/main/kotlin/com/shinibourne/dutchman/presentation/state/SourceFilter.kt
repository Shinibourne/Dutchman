package com.shinibourne.dutchman.presentation.state

import com.shinibourne.dutchman.data.anime.NekoBtSource

/** The filter chips of the sources sheet. Filtering keeps the list's order. */
enum class SourceFilter(val label: String, private val matches: (SourceItem) -> Boolean) {
    ALL("All", { true }),
    FULL_HD("1080p", { it.option.quality == "1080p" }),
    UHD("4K", { it.option.quality == "2160p" }),
    FAST_START("Fast start", { SourceItems.FAST_START_CHIP in it.chips }),
    ENG_SUBS("Eng subs", { NekoBtSource.ENGLISH_SUBS_CHIP in it.chips }),
    INSTANT("Instant", { it.cached });

    fun apply(items: List<SourceItem>): List<SourceItem> = items.filter(matches)

    companion object {
        /** The chips to offer: [INSTANT] only when something is cached, [ENG_SUBS] only when a source says it has them. */
        fun available(items: List<SourceItem>): List<SourceFilter> =
            entries.filter { it !in setOf(INSTANT, ENG_SUBS) || items.any(it.matches) }
    }
}
