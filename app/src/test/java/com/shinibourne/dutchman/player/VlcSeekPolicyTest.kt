package com.shinibourne.dutchman.player

import com.shinibourne.dutchman.ui.player.VlcSeekPolicy
import com.shinibourne.dutchman.ui.player.VlcSeekPolicy.Decision
import org.junit.Assert.assertEquals
import org.junit.Test

class VlcSeekPolicyTest {
    private val target = 180_000L

    @Test fun notSeekable_reopensImmediately() =
        assertEquals(Decision.REOPEN, VlcSeekPolicy.evaluate(false, target, null, 0))

    @Test fun notSeekable_reopensEvenIfTimeLooksRight() =
        assertEquals(Decision.REOPEN, VlcSeekPolicy.evaluate(false, target, target, 100))

    @Test fun seekable_noEventYet_waits() =
        assertEquals(Decision.WAIT, VlcSeekPolicy.evaluate(true, target, null, 0))

    @Test fun seekable_timeNearTarget_confirmed() {
        assertEquals(Decision.CONFIRMED, VlcSeekPolicy.evaluate(true, target, target + 500, 1_000))
        assertEquals(Decision.CONFIRMED, VlcSeekPolicy.evaluate(true, target, target - VlcSeekPolicy.NEAR_TARGET_MS, 1_000))
        assertEquals(Decision.CONFIRMED, VlcSeekPolicy.evaluate(true, target, target + VlcSeekPolicy.NEAR_TARGET_MS, 1_000))
    }

    @Test fun seekable_timeFarFromTarget_waitsUntilTimeout() {
        // Still reporting the old position.
        assertEquals(Decision.WAIT, VlcSeekPolicy.evaluate(true, target, 10_000, 4_999))
        assertEquals(Decision.WAIT, VlcSeekPolicy.evaluate(true, target, target + VlcSeekPolicy.NEAR_TARGET_MS + 1, 1_000))
    }

    @Test fun seekable_noNearEventWithin5s_reopens() {
        assertEquals(Decision.REOPEN, VlcSeekPolicy.evaluate(true, target, null, 5_000))
        assertEquals(Decision.REOPEN, VlcSeekPolicy.evaluate(true, target, 10_000, 5_000))
        assertEquals(Decision.REOPEN, VlcSeekPolicy.evaluate(true, target, null, 12_000))
    }

    @Test fun lateButNearEvent_stillConfirmed() =
        assertEquals(Decision.CONFIRMED, VlcSeekPolicy.evaluate(true, target, target, 6_000))

    @Test fun stillFetching_waitsPastTheTimeout() =
        assertEquals(Decision.WAIT, VlcSeekPolicy.evaluate(true, target, null, 12_000, idleMs = 0))

    @Test fun fetchStopped_reopensOnlyAfter5sIdle() {
        assertEquals(Decision.WAIT, VlcSeekPolicy.evaluate(true, target, null, 10_999, idleMs = 4_999))
        assertEquals(Decision.REOPEN, VlcSeekPolicy.evaluate(true, target, null, 11_000, idleMs = 5_000))
    }

    @Test fun hardCapReopensEvenWhileFetching() {
        assertEquals(Decision.WAIT, VlcSeekPolicy.evaluate(true, target, null, 24_999, idleMs = 0))
        assertEquals(Decision.REOPEN, VlcSeekPolicy.evaluate(true, target, null, 25_000, idleMs = 0))
    }

    @Test fun notSeekableWhileFetching_stillReopens() =
        assertEquals(Decision.REOPEN, VlcSeekPolicy.evaluate(false, target, null, 0, idleMs = 0))

    @Test fun startTimeSeconds() {
        assertEquals(180.973, VlcSeekPolicy.startTimeSeconds(180_973), 0.0)
        assertEquals(0.0, VlcSeekPolicy.startTimeSeconds(-5), 0.0)
    }
}
