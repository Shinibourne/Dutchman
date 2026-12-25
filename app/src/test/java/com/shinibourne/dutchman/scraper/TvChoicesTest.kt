package com.shinibourne.dutchman.scraper

import com.shinibourne.dutchman.data.model.TmdbSeasonSummaryDto
import com.shinibourne.dutchman.data.model.TvShowDto
import com.shinibourne.dutchman.ui.screens.episodeChoices
import com.shinibourne.dutchman.ui.screens.seasonChoices
import org.junit.Assert.assertEquals
import org.junit.Test

class TvChoicesTest {
    private fun show(vararg s: Pair<Int, Int>) = TvShowDto(
        id = 1, name = "X", overview = "",
        seasons = s.map { TmdbSeasonSummaryDto(it.first, it.second) }
    )

    @Test
    fun seasonsFromTmdbSkippingSpecials() {
        assertEquals((1..37).toList(), seasonChoices(show(0 to 5, *(1..37).map { it to 20 }.toTypedArray())))
    }

    @Test
    fun fallbacksWhenNoSeasons() {
        assertEquals((1..10).toList(), seasonChoices(TvShowDto(id = 1, name = "X", overview = "")))
        assertEquals((1..24).toList(), episodeChoices(show(1 to 0), 1))
        assertEquals((1..24).toList(), episodeChoices(show(1 to 10), 2))
    }

    @Test
    fun episodeCountFromSeason() {
        assertEquals((1..12).toList(), episodeChoices(show(10 to 12), 10))
    }
}
