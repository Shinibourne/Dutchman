package com.shinibourne.dutchman.torrent

import com.shinibourne.dutchman.data.torrent.StorageGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StorageGuardTest {
    private val gb = 1024L * 1024 * 1024
    private val mb = 1024L * 1024

    @Test
    fun startNeedsTwoGbAfterReserve() {
        assertTrue(StorageGuard.hasEnoughToStart(2 * gb + 500 * mb))
        assertFalse(StorageGuard.hasEnoughToStart(2 * gb + 500 * mb - 1))
        assertFalse(StorageGuard.hasEnoughToStart(1 * gb))
        assertFalse(StorageGuard.hasEnoughToStart(0))
    }

    @Test
    fun limitIsSmallerOfCapAndFreeMinusReserve() {
        assertEquals(10 * gb, StorageGuard.limit(100 * gb, 10 * gb))
        assertEquals(5 * gb - 500 * mb, StorageGuard.limit(5 * gb, 10 * gb))
    }

    @Test
    fun stopsAtTheCap() {
        assertFalse(StorageGuard.shouldStop(10 * gb - 1, 100 * gb, 10 * gb))
        assertTrue(StorageGuard.shouldStop(10 * gb, 100 * gb, 10 * gb))
        assertTrue(StorageGuard.shouldStop(11 * gb, 100 * gb, 10 * gb))
    }

    @Test
    fun stopsBeforeEatingTheReserveWhenFreeSpaceIsTheLimit() {
        val free = 4 * gb
        val limit = free - 500 * mb
        assertFalse(StorageGuard.shouldStop(limit - 1, free, 10 * gb))
        assertTrue(StorageGuard.shouldStop(limit, free, 10 * gb))
    }

    @Test
    fun defaultCapIsTenGb() {
        assertEquals(10 * gb, StorageGuard.DEFAULT_CACHE_CAP_BYTES)
    }

    @Test
    fun modeSwitchesAtNinetyAndOneHundredPercentOfLimit() {
        val free = 100 * gb
        val cap = 10 * gb
        assertEquals(StorageGuard.Mode.NORMAL, StorageGuard.mode(0, free, cap))
        assertEquals(StorageGuard.Mode.NORMAL, StorageGuard.mode(9 * gb - 1, free, cap))
        assertEquals(StorageGuard.Mode.WINDOW_ONLY, StorageGuard.mode(9 * gb, free, cap))
        assertEquals(StorageGuard.Mode.WINDOW_ONLY, StorageGuard.mode(10 * gb - 1, free, cap))
        assertEquals(StorageGuard.Mode.FULL, StorageGuard.mode(10 * gb, free, cap))
        assertEquals(StorageGuard.Mode.FULL, StorageGuard.mode(12 * gb, free, cap))
    }

    @Test
    fun modeUsesFreeSpaceWhenItIsTheSmallerLimit() {
        val free = 4 * gb // limit = 3.5 GB
        val limit = free - 500 * mb
        assertEquals(StorageGuard.Mode.NORMAL, StorageGuard.mode(limit / 2, free, 10 * gb))
        assertEquals(StorageGuard.Mode.WINDOW_ONLY, StorageGuard.mode(limit * 95 / 100, free, 10 * gb))
        assertEquals(StorageGuard.Mode.FULL, StorageGuard.mode(limit, free, 10 * gb))
    }
}
