package com.shinibourne.dutchman.cast

import com.shinibourne.dutchman.data.cast.DlnaTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DlnaTimeTest {
    @Test fun formatsHoursMinutesSeconds() {
        assertEquals("00:00:00", DlnaTime.format(0))
        assertEquals("00:00:59", DlnaTime.format(59_000))
        assertEquals("00:01:00", DlnaTime.format(60_000))
        assertEquals("01:02:03", DlnaTime.format(3_723_000))
        assertEquals("10:00:00", DlnaTime.format(36_000_000))
    }

    @Test fun formatTruncatesMillisAndClampsNegative() {
        assertEquals("00:00:01", DlnaTime.format(1_999))
        assertEquals("00:00:00", DlnaTime.format(-5_000))
    }

    @Test fun formatKeepsHoursPastTwoDigits() = assertEquals("100:00:00", DlnaTime.format(360_000_000))

    @Test fun parsesWholeSeconds() {
        assertEquals(3_723_000L, DlnaTime.parse("01:02:03"))
        assertEquals(5_000L, DlnaTime.parse("0:00:05"))
        assertEquals(0L, DlnaTime.parse("00:00:00"))
        assertEquals(3_723_000L, DlnaTime.parse("  01:02:03 "))
    }

    @Test fun parsesFractions() {
        assertEquals(5_500L, DlnaTime.parse("00:00:05.500"))
        assertEquals(1_500L, DlnaTime.parse("00:00:01.5"))
        assertEquals(1_012L, DlnaTime.parse("00:00:01.0125"))
    }

    @Test fun notImplementedAndEmptyAreNull() {
        assertNull(DlnaTime.parse("NOT_IMPLEMENTED"))
        assertNull(DlnaTime.parse("not_implemented"))
        assertNull(DlnaTime.parse(""))
        assertNull(DlnaTime.parse("   "))
        assertNull(DlnaTime.parse(null))
    }

    @Test fun garbageIsNull() {
        assertNull(DlnaTime.parse("abc"))
        assertNull(DlnaTime.parse("1:2"))
        assertNull(DlnaTime.parse("00:61:00"))
        assertNull(DlnaTime.parse("00:00:61"))
        assertNull(DlnaTime.parse("aa:bb:cc"))
    }

    @Test fun roundTripsWholeSeconds() {
        for (ms in listOf(0L, 1_000L, 61_000L, 3_599_000L, 7_325_000L)) {
            assertEquals(ms, DlnaTime.parse(DlnaTime.format(ms)))
        }
    }
}
