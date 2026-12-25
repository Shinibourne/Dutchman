package com.shinibourne.dutchman.cast

import android.support.v4.media.session.PlaybackStateCompat
import com.shinibourne.dutchman.data.cast.CastAction
import com.shinibourne.dutchman.data.cast.CastMediaSessionState
import com.shinibourne.dutchman.data.cast.CastNotificationActions
import com.shinibourne.dutchman.data.cast.CastTransportState
import com.shinibourne.dutchman.data.cast.CastVolume
import com.shinibourne.dutchman.data.cast.MiniBarPolicy
import com.shinibourne.dutchman.data.cast.TvEndDetector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TvEndDetectorTest {
    private val duration = 2_700_000L

    @Test fun stoppedWithinSlackOfTheEndIsTheEnd() {
        val d = TvEndDetector()
        assertFalse(d.onPoll(CastTransportState.PLAYING, duration - 1_000, duration))
        // TVs often report position 0 once stopped: the furthest position decides.
        assertTrue(d.onPoll(CastTransportState.STOPPED, 0, duration))
    }

    @Test fun stoppedExactlyAtSlackBoundaryCounts() {
        val d = TvEndDetector()
        d.onPoll(CastTransportState.PLAYING, duration - 2_000, duration)
        assertTrue(d.onPoll(CastTransportState.STOPPED, duration - 2_000, duration))
    }

    @Test fun stoppedMidwayByTheViewerIsNotTheEnd() {
        val d = TvEndDetector()
        d.onPoll(CastTransportState.PLAYING, 600_000, duration)
        assertFalse(d.onPoll(CastTransportState.STOPPED, 600_000, duration))
        assertFalse(d.onPoll(CastTransportState.STOPPED, 0, duration))
    }

    @Test fun stoppedJustOutsideSlackIsNotTheEnd() {
        val d = TvEndDetector()
        d.onPoll(CastTransportState.PLAYING, duration - 30_001, duration)
        assertFalse(d.onPoll(CastTransportState.STOPPED, duration - 30_001, duration))
    }

    @Test fun slackIsThreePercentBetweenFiveAndThirtySeconds() {
        assertEquals(5_000L, TvEndDetector.slackFor(60_000L))
        assertEquals(21_180L, TvEndDetector.slackFor(706_000L)) // an 11:46 episode
        assertEquals(30_000L, TvEndDetector.slackFor(7_200_000L))
    }

    @Test fun shortEpisodeEndingSixSecondsEarlyIsTheEnd() {
        val d = TvEndDetector()
        d.onPoll(CastTransportState.PLAYING, 700_000L, 706_000L)
        assertTrue(d.onPoll(CastTransportState.STOPPED, 0, 706_000L))
    }

    @Test fun lgBackAtStartPausedOrNoMediaAfterTheEndIsTheEnd() {
        val d = TvEndDetector()
        d.onPoll(CastTransportState.PLAYING, duration - 4_000, duration)
        assertTrue(d.onPoll(CastTransportState.PAUSED, 0, duration))
        assertTrue(d.onPoll(CastTransportState.NO_MEDIA, 0, duration))
    }

    @Test fun pausedMidwayAtTheStartIsNotTheEnd() {
        val d = TvEndDetector()
        d.onPoll(CastTransportState.PLAYING, 600_000, duration)
        assertFalse(d.onPoll(CastTransportState.PAUSED, 0, duration))
    }

    @Test fun playingNearTheEndIsNotYetTheEnd() {
        val d = TvEndDetector()
        assertFalse(d.onPoll(CastTransportState.PLAYING, duration - 500, duration))
        assertFalse(d.onPoll(CastTransportState.PAUSED, duration - 500, duration))
    }

    @Test fun unknownDurationNeverEnds() {
        val d = TvEndDetector()
        d.onPoll(CastTransportState.PLAYING, 5_000, -1)
        assertFalse(d.onPoll(CastTransportState.STOPPED, 5_000, -1))
    }

    @Test fun resetForgetsTheFurthestPosition() {
        val d = TvEndDetector()
        d.onPoll(CastTransportState.PLAYING, duration - 100, duration)
        d.reset()
        assertFalse(d.onPoll(CastTransportState.STOPPED, 0, duration))
    }
}

class MiniBarPolicyTest {
    @Test fun showsWhileCastingOnOrdinaryScreens() {
        assertTrue(MiniBarPolicy.visible(true, "home"))
        assertTrue(MiniBarPolicy.visible(true, "search?filter={filter}"))
        assertTrue(MiniBarPolicy.visible(true, "movie_detail/{movieId}"))
        assertTrue(MiniBarPolicy.visible(true, "tv_detail/{tvId}"))
        assertTrue(MiniBarPolicy.visible(true, "anime_detail/{anilistId}"))
        assertTrue(MiniBarPolicy.visible(true, "settings"))
    }

    @Test fun hiddenOnTheRemote() {
        assertFalse(MiniBarPolicy.visible(true, "player/{streamUrl}"))
        assertFalse(MiniBarPolicy.visible(true, MiniBarPolicy.CAST_REMOTE_ROUTE))
    }

    @Test fun hiddenWhenNotCasting() {
        assertFalse(MiniBarPolicy.visible(false, "home"))
    }

    @Test fun hiddenWithoutARoute() {
        assertFalse(MiniBarPolicy.visible(true, null))
    }

    @Test fun contentPaddingIsTheBarHeightWhileShowing() {
        assertEquals(64, MiniBarPolicy.contentPaddingDp(true))
        assertEquals(0, MiniBarPolicy.contentPaddingDp(false))
    }
}

class CastVolumeTest {
    @Test fun stepsUpAndDownByFive() {
        assertEquals(35, CastVolume.step(30, 1))
        assertEquals(25, CastVolume.step(30, -1))
    }

    @Test fun clampsAtTheEnds() {
        assertEquals(100, CastVolume.step(100, 1))
        assertEquals(100, CastVolume.step(98, 1))
        assertEquals(0, CastVolume.step(0, -1))
        assertEquals(0, CastVolume.step(3, -1))
    }

    @Test fun offGridValuesSnapToTheGrid() {
        assertEquals(50, CastVolume.step(47, 1))
        assertEquals(45, CastVolume.step(47, -1))
        assertEquals(50, CastVolume.step(46, 1))
    }

    @Test fun outOfRangeInputIsClamped() {
        assertEquals(100, CastVolume.step(250, 1))
        assertEquals(0, CastVolume.step(-20, -1))
        assertEquals(100, CastVolume.clamp(140))
        assertEquals(0, CastVolume.clamp(-3))
        assertEquals(42, CastVolume.clamp(42))
    }

    @Test fun zeroDirectionKeepsTheLevel() {
        assertEquals(40, CastVolume.step(40, 0))
    }
}

class CastNotificationActionsTest {
    @Test fun playingOffersPause() {
        assertEquals(
            listOf(CastAction.REWIND, CastAction.PAUSE, CastAction.FORWARD, CastAction.STOP),
            CastNotificationActions.forState(playing = true)
        )
    }

    @Test fun pausedOffersPlay() {
        assertEquals(
            listOf(CastAction.REWIND, CastAction.PLAY, CastAction.FORWARD, CastAction.STOP),
            CastNotificationActions.forState(playing = false)
        )
    }

    @Test fun compactViewShowsTheFirstThree() {
        assertEquals(listOf(0, 1, 2), CastNotificationActions.COMPACT_INDICES.toList())
    }
}

class CastMediaSessionStateTest {
    @Test fun mapsEveryTransportState() {
        assertEquals(PlaybackStateCompat.STATE_PLAYING, CastMediaSessionState.stateOf(CastTransportState.PLAYING))
        assertEquals(PlaybackStateCompat.STATE_PAUSED, CastMediaSessionState.stateOf(CastTransportState.PAUSED))
        assertEquals(PlaybackStateCompat.STATE_BUFFERING, CastMediaSessionState.stateOf(CastTransportState.BUFFERING))
        assertEquals(PlaybackStateCompat.STATE_BUFFERING, CastMediaSessionState.stateOf(CastTransportState.UNKNOWN))
        assertEquals(PlaybackStateCompat.STATE_STOPPED, CastMediaSessionState.stateOf(CastTransportState.STOPPED))
        assertEquals(PlaybackStateCompat.STATE_STOPPED, CastMediaSessionState.stateOf(CastTransportState.NO_MEDIA))
        assertEquals(PlaybackStateCompat.STATE_ERROR, CastMediaSessionState.stateOf(CastTransportState.LOST))
    }

    @Test fun onlyPlayingAdvancesThePosition() {
        assertEquals(1f, CastMediaSessionState.speedOf(CastTransportState.PLAYING), 0f)
        assertEquals(0f, CastMediaSessionState.speedOf(CastTransportState.PAUSED), 0f)
        assertEquals(0f, CastMediaSessionState.speedOf(CastTransportState.BUFFERING), 0f)
    }

    @Test fun actionsIncludeSeekAndTheTenSecondSkips() {
        val actions = CastMediaSessionState.ACTIONS
        assertTrue(actions and PlaybackStateCompat.ACTION_SEEK_TO != 0L)
        assertTrue(actions and PlaybackStateCompat.ACTION_REWIND != 0L)
        assertTrue(actions and PlaybackStateCompat.ACTION_FAST_FORWARD != 0L)
        assertTrue(actions and PlaybackStateCompat.ACTION_STOP != 0L)
    }
}
