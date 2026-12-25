package com.shinibourne.dutchman.player

import com.shinibourne.dutchman.data.playback.AutoplayPolicy
import com.shinibourne.dutchman.ui.player.SwipePolicy
import com.shinibourne.dutchman.ui.player.SwipeSide
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerGesturesTest {
    @Test
    fun leftHalfIsBrightnessRightHalfIsVolume() {
        assertEquals(SwipeSide.BRIGHTNESS, SwipePolicy.side(100f, 1000f))
        assertEquals(SwipeSide.VOLUME, SwipePolicy.side(600f, 1000f))
    }

    @Test
    fun edgeStartsAreLeftToTheSystem() {
        assertTrue(SwipePolicy.startsInEdge(10f, 400f, 40f))
        assertTrue(SwipePolicy.startsInEdge(380f, 400f, 40f))
        assertFalse(SwipePolicy.startsInEdge(200f, 400f, 40f))
    }

    @Test
    fun onlyClearlyVerticalDragsAreSwipes() {
        assertTrue(SwipePolicy.isVertical(dx = 5f, dy = 30f, slop = 20f))
        assertFalse(SwipePolicy.isVertical(dx = 25f, dy = 30f, slop = 20f))
        assertFalse(SwipePolicy.isVertical(dx = 0f, dy = 10f, slop = 20f))
        assertTrue(SwipePolicy.isHorizontal(dx = 30f, dy = 10f, slop = 20f))
    }

    @Test
    fun swipingUpRaisesAndClamps() {
        // 60% of a 1000 px screen is the full range.
        assertEquals(0.75f, SwipePolicy.level(0.5f, -150f, 1000f), 0.001f)
        assertEquals(0.25f, SwipePolicy.level(0.5f, 150f, 1000f), 0.001f)
        assertEquals(1f, SwipePolicy.level(0.9f, -900f, 1000f), 0.001f)
        assertEquals(0f, SwipePolicy.level(0.1f, 900f, 1000f), 0.001f)
        assertEquals(60, SwipePolicy.percent(0.6f))
    }

    @Test
    fun countdownOnlyAfterTheEndWithANextEpisode() {
        assertTrue(AutoplayPolicy.shouldCountDown(ended = true, hasNext = true, autoplayOn = true, blocked = false, cancelled = false))
        assertFalse(AutoplayPolicy.shouldCountDown(ended = false, hasNext = true, autoplayOn = true, blocked = false, cancelled = false))
        assertFalse(AutoplayPolicy.shouldCountDown(ended = true, hasNext = false, autoplayOn = true, blocked = false, cancelled = false))
        assertFalse(AutoplayPolicy.shouldCountDown(ended = true, hasNext = true, autoplayOn = false, blocked = false, cancelled = false))
        assertFalse(AutoplayPolicy.shouldCountDown(ended = true, hasNext = true, autoplayOn = true, blocked = true, cancelled = false))
        assertFalse(AutoplayPolicy.shouldCountDown(ended = true, hasNext = true, autoplayOn = true, blocked = false, cancelled = true))
    }

    @Test
    fun stoppedAtTheEndCountsAsEnded() {
        assertTrue(AutoplayPolicy.isEnded(true, 0L, 0L, playing = false, buffering = false))
        assertTrue(AutoplayPolicy.isEnded(false, 2_639_000L, 2_640_000L, playing = false, buffering = false))
        assertFalse(AutoplayPolicy.isEnded(false, 2_639_000L, 2_640_000L, playing = true, buffering = false))
        assertFalse(AutoplayPolicy.isEnded(false, 2_639_000L, 2_640_000L, playing = false, buffering = true))
        assertFalse(AutoplayPolicy.isEnded(false, 1_000_000L, 2_640_000L, playing = false, buffering = false))
        assertFalse(AutoplayPolicy.isEnded(false, 1_000L, -1L, playing = false, buffering = false))
    }
}
