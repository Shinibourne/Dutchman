package com.shinibourne.dutchman.data.cast

import android.support.v4.media.session.PlaybackStateCompat
import com.shinibourne.dutchman.data.playback.AutoplayPolicy

/** TV volume steps on the 0..100 scale. */
object CastVolume {
    const val MIN = 0
    const val MAX = 100
    const val STEP = 5

    fun clamp(value: Int): Int = value.coerceIn(MIN, MAX)

    /**
     * One step up ([direction] > 0) or down ([direction] < 0) from [current], landing on a multiple of [STEP] and
     * kept inside 0..100. 47 up is 50, 47 down is 45; 0 down stays 0 and 100 up stays 100.
     */
    fun step(current: Int, direction: Int): Int {
        val from = clamp(current)
        return when {
            direction > 0 -> clamp((from / STEP + 1) * STEP)
            direction < 0 -> clamp(((from + STEP - 1) / STEP - 1) * STEP)
            else -> from
        }
    }
}

/**
 * Decides, from the TV's own reports, whether an episode ran to its end. A TV falls back to STOPPED (often with
 * position 0) both at the end of the video and when the viewer presses Stop on its remote, so the furthest position
 * seen decides: stopped within [AutoplayPolicy.END_SLACK_MS] of the duration is the end, stopped earlier is the viewer.
 */
class TvEndDetector(private val slackMs: Long? = null) {
    private var furthestMs = 0L

    /** The furthest position seen while playing; for the end-check log. */
    val furthestPositionMs: Long get() = furthestMs

    /** Feed every poll. Returns true once the episode is judged to have ended. */
    fun onPoll(state: CastTransportState, positionMs: Long, durationMs: Long): Boolean {
        if (state == CastTransportState.PLAYING || state == CastTransportState.PAUSED ||
            state == CastTransportState.BUFFERING
        ) {
            furthestMs = maxOf(furthestMs, positionMs)
        }
        return isEnd(state, furthestMs, durationMs, slackMs ?: slackFor(durationMs), positionMs)
    }

    fun reset() {
        furthestMs = 0L
    }

    companion object {
        /**
         * Wider than the phone's [AutoplayPolicy.END_SLACK_MS]: the TV is polled once a second and some (LG) stop
         * reporting the position a few seconds before the real end.
         */
        const val TV_END_SLACK_MS = 5_000L

        /** Upper bound for long videos: a stop in the last 30 s counts as the end. */
        const val TV_END_SLACK_MAX_MS = 30_000L

        /**
         * How close to the reported duration counts as the end: 3 % of it, between 5 s and 30 s. A file's duration
         * header is often a few seconds longer than what the TV actually plays (11:46 reported, video over at 11:40).
         */
        fun slackFor(durationMs: Long): Long =
            (durationMs * 3 / 100).coerceIn(TV_END_SLACK_MS, TV_END_SLACK_MAX_MS)

        /** A TV that went back to the start after the end (LG: PAUSED at 00:00) is at the end too. */
        const val BACK_AT_START_MS = 2_000L

        fun isEnd(
            state: CastTransportState,
            furthestPositionMs: Long,
            durationMs: Long,
            slackMs: Long = slackFor(durationMs),
            positionMs: Long = 0L
        ): Boolean {
            if (durationMs <= 0 || furthestPositionMs < durationMs - slackMs) return false
            return when (state) {
                CastTransportState.STOPPED, CastTransportState.NO_MEDIA -> true
                CastTransportState.PAUSED, CastTransportState.UNKNOWN -> positionMs in 0..BACK_AT_START_MS
                else -> false
            }
        }
    }
}

/** Where the mini casting bar shows. */
object MiniBarPolicy {
    /** The remote lives in the player screen and in its own route; the bar would repeat it there. */
    fun remoteOnScreen(route: String?): Boolean =
        route != null && (route.startsWith("player/") || route == CAST_REMOTE_ROUTE)

    /** Only while the TV is playing, on any screen except the remote. Unknown route (no screen yet): hidden. */
    fun visible(casting: Boolean, route: String?): Boolean =
        casting && route != null && !remoteOnScreen(route)

    const val HEIGHT_DP = 64

    /** Bottom padding that scrolling content needs while the bar shows. */
    fun contentPaddingDp(visible: Boolean): Int = if (visible) HEIGHT_DP else 0

    const val CAST_REMOTE_ROUTE = "cast_remote"
}

/** The buttons of the lock-screen / notification controls. */
enum class CastAction { REWIND, PLAY, PAUSE, FORWARD, STOP }

object CastNotificationActions {
    const val SKIP_MS = 10_000L

    /** Always four: −10, play or pause (whichever is the next action), +10, Stop. */
    fun forState(playing: Boolean): List<CastAction> =
        listOf(CastAction.REWIND, if (playing) CastAction.PAUSE else CastAction.PLAY, CastAction.FORWARD, CastAction.STOP)

    /** Indices of the buttons the collapsed notification shows: −10, play/pause, +10. */
    val COMPACT_INDICES: IntArray = intArrayOf(0, 1, 2)
}

/** CastTransportState → MediaSession PlaybackState. */
object CastMediaSessionState {
    const val ACTIONS: Long = PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
        PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_SEEK_TO or
        PlaybackStateCompat.ACTION_REWIND or PlaybackStateCompat.ACTION_FAST_FORWARD or PlaybackStateCompat.ACTION_STOP

    fun stateOf(state: CastTransportState): Int = when (state) {
        CastTransportState.PLAYING -> PlaybackStateCompat.STATE_PLAYING
        CastTransportState.PAUSED -> PlaybackStateCompat.STATE_PAUSED
        CastTransportState.BUFFERING, CastTransportState.UNKNOWN -> PlaybackStateCompat.STATE_BUFFERING
        CastTransportState.STOPPED, CastTransportState.NO_MEDIA -> PlaybackStateCompat.STATE_STOPPED
        CastTransportState.LOST -> PlaybackStateCompat.STATE_ERROR
    }

    /** The position keeps moving only while PLAYING. */
    fun speedOf(state: CastTransportState): Float = if (state == CastTransportState.PLAYING) 1f else 0f
}
