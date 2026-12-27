package com.shinibourne.dutchman.player

import com.shinibourne.dutchman.ui.player.ExoBuffer
import org.junit.Assert.assertEquals
import org.junit.Test

class ExoBufferTest {
    private val mb = 1024L * 1024

    @Test fun followsTheHeapWithinLimits() {
        assertEquals((64 * mb).toInt(), ExoBuffer.bytes(512 * mb))
        assertEquals((64 * mb).toInt(), ExoBuffer.bytes(256 * mb))
        assertEquals((32 * mb).toInt(), ExoBuffer.bytes(128 * mb))
        assertEquals((24 * mb).toInt(), ExoBuffer.bytes(64 * mb))
        assertEquals((64 * mb).toInt(), ExoBuffer.bytes(Long.MAX_VALUE))
    }
}
