package com.shinibourne.dutchman.playback

import com.shinibourne.dutchman.data.torrent.StreamPlan
import com.shinibourne.dutchman.ui.screens.PlayerPolicy
import com.shinibourne.dutchman.ui.screens.SlowSourcePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SlowSourcePolicyTest {
    // 2 MB/s estimated bitrate -> slow below 4 MB/s
    private val bitrate = 2L * 1024 * 1024

    @Test fun notSlowBefore20Seconds() {
        assertFalse(SlowSourcePolicy.isSlow(20_000, 0, bitrate))
        assertFalse(SlowSourcePolicy.isSlow(5_000, 0, bitrate))
    }

    @Test fun slowAfter20SecondsWhenRateBelowTwiceBitrate() {
        assertTrue(SlowSourcePolicy.isSlow(20_001, 0, bitrate))
        assertTrue(SlowSourcePolicy.isSlow(30_000, 3L * 1024 * 1024, bitrate))
        assertTrue(SlowSourcePolicy.isSlow(30_000, 2 * bitrate - 1, bitrate))
    }

    @Test fun notSlowWhenRateAtLeastTwiceBitrate() {
        assertFalse(SlowSourcePolicy.isSlow(60_000, 2 * bitrate, bitrate))
        assertFalse(SlowSourcePolicy.isSlow(60_000, 10L * 1024 * 1024, bitrate))
    }

    @Test fun usesDefaultEstimateScale() {
        assertTrue(SlowSourcePolicy.isSlow(25_000, 1024, StreamPlan.DEFAULT_BYTES_PER_SEC))
    }

    @Test fun transferSummary() {
        assertEquals("0 peers · 0 KB/s", PlayerPolicy.transferSummary(0, 0))
        assertEquals("1 peer · 850 KB/s", PlayerPolicy.transferSummary(1, 850L * 1024))
        assertEquals("12 peers · 1.5 MB/s", PlayerPolicy.transferSummary(12, 1_572_864))
    }
}
