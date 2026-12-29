package com.shinibourne.dutchman.presentation

import com.shinibourne.dutchman.data.anime.AniListParser
import com.shinibourne.dutchman.ui.screens.isNearEnd
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PosterPagingTest {
    @Test fun nextPageIsRequestedNearTheEnd() {
        assertFalse(isNearEnd(13, 20))
        assertTrue(isNearEnd(14, 20))
        assertTrue(isNearEnd(20, 20))
        assertFalse(isNearEnd(-1, 3))
        assertFalse(isNearEnd(0, 0))
    }

    @Test fun animeRowPageReadsItemsAndWhetherThereIsMore() {
        val page = AniListParser.rowPage(
            """{"data":{"results":{"pageInfo":{"hasNextPage":true},"media":[{"id":5,"title":{"romaji":"A"}}]}}}"""
        )
        assertEquals(listOf(5), page.items.map { it.id })
        assertTrue(page.hasNext)
        assertFalse(AniListParser.rowPage("""{"data":{"results":{"media":[]}}}""").hasNext)
    }
}
