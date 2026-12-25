package com.shinibourne.dutchman.torrent

import com.shinibourne.dutchman.data.torrent.RangeParser
import com.shinibourne.dutchman.data.torrent.RangeResult
import org.junit.Assert.assertEquals
import org.junit.Test

class RangeParserTest {
    private val len = 1000L

    private fun sat(s: Long, e: Long) = RangeResult.Satisfiable(s, e)

    @Test fun noHeader() {
        assertEquals(RangeResult.None, RangeParser.parse(null, len))
        assertEquals(RangeResult.None, RangeParser.parse("  ", len))
    }

    @Test fun closedRange() = assertEquals(sat(0, 499), RangeParser.parse("bytes=0-499", len))

    @Test fun openEnded() = assertEquals(sat(500, 999), RangeParser.parse("bytes=500-", len))

    @Test fun suffix() = assertEquals(sat(900, 999), RangeParser.parse("bytes=-100", len))

    @Test fun suffixLargerThanFile() = assertEquals(sat(0, 999), RangeParser.parse("bytes=-5000", len))

    @Test fun endClamped() = assertEquals(sat(990, 999), RangeParser.parse("bytes=990-5000", len))

    @Test fun singleByte() = assertEquals(sat(0, 0), RangeParser.parse("bytes=0-0", len))

    @Test fun lastByte() = assertEquals(sat(999, 999), RangeParser.parse("bytes=999-999", len))

    @Test fun caseInsensitiveUnitAndSpaces() =
        assertEquals(sat(1, 2), RangeParser.parse(" Bytes= 1 - 2 ", len))

    @Test fun multiRangeUsesFirst() = assertEquals(sat(0, 9), RangeParser.parse("bytes=0-9,20-29", len))

    @Test fun startBeyondEnd() {
        assertEquals(RangeResult.Unsatisfiable, RangeParser.parse("bytes=1000-", len))
        assertEquals(RangeResult.Unsatisfiable, RangeParser.parse("bytes=2000-3000", len))
    }

    @Test fun zeroSuffix() = assertEquals(RangeResult.Unsatisfiable, RangeParser.parse("bytes=-0", len))

    @Test fun emptyResource() {
        assertEquals(RangeResult.Unsatisfiable, RangeParser.parse("bytes=0-", 0))
        assertEquals(RangeResult.Unsatisfiable, RangeParser.parse("bytes=-5", 0))
    }

    @Test fun malformedIgnored() {
        assertEquals(RangeResult.None, RangeParser.parse("bytes=abc", len))
        assertEquals(RangeResult.None, RangeParser.parse("bytes=5-2", len))
        assertEquals(RangeResult.None, RangeParser.parse("bytes=-", len))
        assertEquals(RangeResult.None, RangeParser.parse("bytes=a-b", len))
        assertEquals(RangeResult.None, RangeParser.parse("items=0-5", len))
        assertEquals(RangeResult.None, RangeParser.parse("bytes=-+5", len))
    }

    @Test fun satisfiableLength() = assertEquals(500L, RangeResult.Satisfiable(0, 499).length)
}
