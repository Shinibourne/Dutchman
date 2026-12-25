package com.shinibourne.dutchman.playback

import com.shinibourne.dutchman.data.playback.PlaybackItem
import com.shinibourne.dutchman.data.playback.ResumeEntry
import com.shinibourne.dutchman.data.playback.ResumePolicy
import com.shinibourne.dutchman.data.playback.ResumePolicy.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ResumePolicyTest {
    private val twoHours = 7_200_000L

    @Test
    fun keyIsTmdbIdForMovies() {
        assertEquals("603", PlaybackItem(603, null, null, "abc", null).key)
    }

    @Test
    fun keyIncludesSeasonAndEpisodeForTv() {
        assertEquals("1399:2:5", PlaybackItem(1399, 2, 5, "abc", 3).key)
    }

    @Test
    fun midwayPositionIsSaved() {
        assertEquals(Decision.SAVE, ResumePolicy.evaluate(3_600_000, twoHours))
    }

    @Test
    fun exactly95PercentIsStillSaved() {
        assertEquals(Decision.SAVE, ResumePolicy.evaluate(twoHours * 95 / 100, twoHours))
    }

    @Test
    fun beyond95PercentClears() {
        assertEquals(Decision.CLEAR, ResumePolicy.evaluate(twoHours * 95 / 100 + 1, twoHours))
        assertEquals(Decision.CLEAR, ResumePolicy.evaluate(twoHours, twoHours))
    }

    @Test
    fun veryEarlyPositionIsSkipped() {
        assertEquals(Decision.SKIP, ResumePolicy.evaluate(0, twoHours))
        assertEquals(Decision.SKIP, ResumePolicy.evaluate(ResumePolicy.MIN_RESUME_MS - 1, twoHours))
        assertEquals(Decision.SAVE, ResumePolicy.evaluate(ResumePolicy.MIN_RESUME_MS, twoHours))
    }

    @Test
    fun unknownDurationSavesButNeverClears() {
        assertEquals(Decision.SAVE, ResumePolicy.evaluate(5_000_000, -1))
        assertEquals(Decision.SKIP, ResumePolicy.evaluate(1_000, -1))
    }

    @Test
    fun negativePositionIsSkipped() {
        assertEquals(Decision.SKIP, ResumePolicy.evaluate(-1, twoHours))
    }

    @Test
    fun offerOnlyForUnwatchedEntries() {
        assertTrue(ResumePolicy.shouldOffer(ResumeEntry(600_000, twoHours, "abc", null)))
        assertFalse(ResumePolicy.shouldOffer(ResumeEntry(5_000, twoHours, "abc", null)))
        assertFalse(ResumePolicy.shouldOffer(ResumeEntry(twoHours - 1_000, twoHours, "abc", null)))
    }

    @Test
    fun entryRoundTrips() {
        val entry = ResumeEntry(123_456, twoHours, "0123456789abcdef", 4)
        assertEquals(entry, ResumeEntry.decode(entry.encode()))
    }

    @Test
    fun entryRoundTripsWithoutFileIdxOrDuration() {
        val entry = ResumeEntry(98_000, -1, "deadbeef", null)
        assertEquals(entry, ResumeEntry.decode(entry.encode()))
    }

    @Test
    fun malformedEntriesDecodeToNull() {
        assertNull(ResumeEntry.decode(""))
        assertNull(ResumeEntry.decode("1;2;abc"))
        assertNull(ResumeEntry.decode("x;2;abc;1"))
        assertNull(ResumeEntry.decode("-5;2;abc;1"))
    }

    @Test
    fun formatsPositions() {
        assertEquals("00:00", ResumePolicy.formatPosition(0))
        assertEquals("42:17", ResumePolicy.formatPosition(2_537_000))
        assertEquals("59:59", ResumePolicy.formatPosition(3_599_999))
        assertEquals("1:02:17", ResumePolicy.formatPosition(3_737_000))
    }
}
