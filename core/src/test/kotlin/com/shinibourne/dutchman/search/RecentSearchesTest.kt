package com.shinibourne.dutchman.search

import com.shinibourne.dutchman.data.search.RecentSearches
import org.junit.Assert.assertEquals
import org.junit.Test

class RecentSearchesTest {

    @Test
    fun newestComesFirst() {
        val list = RecentSearches.add(RecentSearches.add(emptyList(), "dune"), "frieren")
        assertEquals(listOf("frieren", "dune"), list)
    }

    @Test
    fun repeatingASearchMovesItToTheFrontWithoutDuplicates() {
        val list = listOf("c", "b", "a")
        assertEquals(listOf("a", "c", "b"), RecentSearches.add(list, "a"))
    }

    @Test
    fun duplicatesIgnoreCaseAndSpacingAndTheNewestSpellingWins() {
        val list = RecentSearches.add(listOf("Dune", "Frieren"), "  dUNE ")
        assertEquals(listOf("dUNE", "Frieren"), list)
        assertEquals(listOf("one piece"), RecentSearches.add(listOf("One Piece"), "  one   piece "))
    }

    @Test
    fun keepsOnlyTheLastTen() {
        var list = emptyList<String>()
        for (i in 1..12) list = RecentSearches.add(list, "query $i")
        assertEquals(10, list.size)
        assertEquals("query 12", list.first())
        assertEquals("query 3", list.last())
    }

    @Test
    fun blankQueriesAreNotAdded() {
        val list = listOf("dune")
        assertEquals(list, RecentSearches.add(list, "   "))
        assertEquals(list, RecentSearches.add(list, ""))
    }

    @Test
    fun removeIgnoresCase() {
        assertEquals(listOf("frieren"), RecentSearches.remove(listOf("Dune", "frieren"), "DUNE"))
        assertEquals(listOf("dune"), RecentSearches.remove(listOf("dune"), "other"))
    }

    @Test
    fun encodeThenDecodeKeepsOrderAndText() {
        val list = listOf("dune", "Spirited \"Away\"", "ünïcode ★")
        assertEquals(list, RecentSearches.decode(RecentSearches.encode(list)))
    }

    @Test
    fun decodeGivesEmptyForMissingOrDamagedData() {
        assertEquals(emptyList<String>(), RecentSearches.decode(null))
        assertEquals(emptyList<String>(), RecentSearches.decode(""))
        assertEquals(emptyList<String>(), RecentSearches.decode("not json"))
        assertEquals(emptyList<String>(), RecentSearches.decode("""{"a":1}"""))
    }
}
