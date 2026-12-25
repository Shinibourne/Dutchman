package com.shinibourne.dutchman.ui.player

import kotlin.math.abs

/**
 * Decides when a LibVLC seek is given up on and the media is re-opened at the target instead
 * (`:start-time=<seconds>` on a fresh `Media`). Pure so it can be unit-tested.
 */
object VlcSeekPolicy {
    /** How long a native seek gets, once the stream is no longer fetching, to produce a `TimeChanged` near the target. */
    const val CONFIRM_TIMEOUT_MS = 5_000L

    /** Hard cap on the wait, fetching or not. */
    const val MAX_WAIT_MS = 25_000L

    /** How often a pending seek is re-checked. */
    const val POLL_MS = 500L

    /** A reported time within this distance of the target counts as "the seek landed". */
    const val NEAR_TARGET_MS = 2_000L

    enum class Decision {
        /** The seek landed (a `TimeChanged` near the target arrived). */
        CONFIRMED,

        /** Seek issued, nothing to conclude yet. */
        WAIT,

        /** Native seeking doesn't work for this input: re-open at the target. */
        REOPEN
    }

    /**
     * @param seekable what `MediaPlayer.isSeekable()` reports now
     * @param lastTimeMs latest `TimeChanged` time seen since the seek was issued, or null if none
     * @param elapsedMs time since the seek was issued
     * @param idleMs time since the stream was last seen fetching ([elapsedMs] if it never was)
     */
    fun evaluate(
        seekable: Boolean,
        targetMs: Long,
        lastTimeMs: Long?,
        elapsedMs: Long,
        idleMs: Long = elapsedMs
    ): Decision = when {
        !seekable -> Decision.REOPEN
        lastTimeMs != null && abs(lastTimeMs - targetMs) <= NEAR_TARGET_MS -> Decision.CONFIRMED
        idleMs >= CONFIRM_TIMEOUT_MS || elapsedMs >= MAX_WAIT_MS -> Decision.REOPEN
        else -> Decision.WAIT
    }

    /** `:start-time` value in seconds for a target in ms. */
    fun startTimeSeconds(targetMs: Long): Double = targetMs.coerceAtLeast(0L) / 1000.0
}
