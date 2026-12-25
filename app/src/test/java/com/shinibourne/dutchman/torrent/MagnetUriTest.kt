package com.shinibourne.dutchman.torrent

import com.shinibourne.dutchman.data.torrent.MagnetUri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MagnetUriTest {
    @Test
    fun defaultTrackersAreAddedWhenSourceHasNone() {
        assertEquals(MagnetUri.DEFAULT_TRACKERS, MagnetUri.mergeTrackers(emptyList()))
    }

    @Test
    fun sourceTrackersComeFirstAndDefaultsAreDeduped() {
        val dup = MagnetUri.DEFAULT_TRACKERS[0].uppercase() + "/"
        val merged = MagnetUri.mergeTrackers(listOf("udp://t.example:80/announce", " ", dup))
        assertEquals("udp://t.example:80/announce", merged[0])
        assertEquals(dup, merged[1]) // the source's spelling wins; the default is not added a second time
        assertEquals(1 + MagnetUri.DEFAULT_TRACKERS.size, merged.size)
    }

    @Test
    fun defaultListIsTheFourPublicTrackers() {
        assertEquals(4, MagnetUri.DEFAULT_TRACKERS.size)
        assertTrue(MagnetUri.DEFAULT_TRACKERS.all { it.startsWith("udp://") })
        assertEquals(MagnetUri.DEFAULT_TRACKERS.size, MagnetUri.DEFAULT_TRACKERS.distinct().size)
    }
}
