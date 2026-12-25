package com.shinibourne.dutchman.player

import com.shinibourne.dutchman.data.library.LibraryKind
import com.shinibourne.dutchman.data.torrent.StreamState
import com.shinibourne.dutchman.ui.player.BackendKind
import com.shinibourne.dutchman.ui.player.PlayerTitles
import com.shinibourne.dutchman.ui.player.TapZone
import com.shinibourne.dutchman.ui.player.TapZones
import com.shinibourne.dutchman.ui.player.TransferDot
import com.shinibourne.dutchman.ui.player.TransferPills
import com.shinibourne.dutchman.ui.player.backendLabel
import com.shinibourne.dutchman.ui.player.otherBackend
import com.shinibourne.dutchman.ui.screens.PlayerPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerChromeTest {
    // --- title / subtitle ---

    @Test
    fun tvSubtitleHasSeasonEpisodeAndTitle() {
        assertEquals("S2 · E5 · The Door", PlayerTitles.subtitle(LibraryKind.TV, 2, 5, "The Door", null))
    }

    @Test
    fun tvSubtitleOmitsUnknownParts() {
        assertEquals("S2 · E5", PlayerTitles.subtitle(LibraryKind.TV, 2, 5, null, null))
        assertEquals("S2 · E5", PlayerTitles.subtitle(LibraryKind.TV, 2, 5, "  ", null))
        assertEquals("E5 · The Door", PlayerTitles.subtitle(LibraryKind.TV, null, 5, "The Door", null))
        assertEquals("S2", PlayerTitles.subtitle(LibraryKind.TV, 2, null, null, null))
        assertNull(PlayerTitles.subtitle(LibraryKind.TV, null, null, null, null))
    }

    @Test
    fun animeSubtitleHasEpisodeAndTitle() {
        assertEquals("Episode 12 · Rebirth", PlayerTitles.subtitle(LibraryKind.ANIME, null, 12, "Rebirth", null))
        assertEquals("Episode 12", PlayerTitles.subtitle(LibraryKind.ANIME, null, 12, null, null))
        assertEquals("Rebirth", PlayerTitles.subtitle(LibraryKind.ANIME, null, null, "Rebirth", null))
        assertNull(PlayerTitles.subtitle(LibraryKind.ANIME, null, null, null, null))
    }

    @Test
    fun movieSubtitleIsTheYear() {
        assertEquals("1999", PlayerTitles.subtitle(LibraryKind.MOVIE, null, null, null, 1999))
        assertNull(PlayerTitles.subtitle(LibraryKind.MOVIE, null, null, null, null))
        assertNull(PlayerTitles.subtitle(LibraryKind.MOVIE, null, null, "ignored", 0))
    }

    @Test
    fun titleFallsBackToTheSourceLabel() {
        assertEquals("Show", PlayerTitles.title("Show", "Show.S02E05.1080p.mkv"))
        assertEquals("Show.S02E05.1080p.mkv", PlayerTitles.title(null, "Show.S02E05.1080p.mkv"))
        assertEquals("Show.S02E05.1080p.mkv", PlayerTitles.title(" ", "Show.S02E05.1080p.mkv"))
        assertNull(PlayerTitles.title(null, null))
    }

    // --- peers pill ---

    @Test
    fun pillIsGreenWhenReady() {
        val pill = TransferPills.of(StreamState.READY, backendBuffering = false, peers = 14, downloadBytesPerSec = 850 * 1024L)
        assertEquals("14 peers · 850 KB/s", pill.text)
        assertEquals(TransferDot.READY, pill.dot)
    }

    @Test
    fun pillIsGoldWhileBufferingOrStalled() {
        assertEquals(TransferDot.BUSY, TransferPills.of(StreamState.BUFFERING, false, 3, 0).dot)
        assertEquals(TransferDot.BUSY, TransferPills.of(StreamState.STALLED, false, 3, 0).dot)
        assertEquals(TransferDot.BUSY, TransferPills.of(StreamState.READY, true, 3, 0).dot)
    }

    @Test
    fun pillTextMatchesTheBufferingSummary() {
        val bytes = 3_565_158L
        assertEquals(PlayerPolicy.transferSummary(14, bytes), TransferPills.of(StreamState.READY, false, 14, bytes).text)
        assertEquals("1 peer · 0 KB/s", TransferPills.of(StreamState.READY, false, 1, 0).text)
    }

    // --- double-tap zones ---

    @Test
    fun leftThirdSeeksBackAndRightThirdForward() {
        assertEquals(TapZone.LEFT, TapZones.zone(10f, 900f))
        assertEquals(TapZone.LEFT, TapZones.zone(299f, 900f))
        assertEquals(TapZone.RIGHT, TapZones.zone(601f, 900f))
        assertEquals(TapZone.RIGHT, TapZones.zone(899f, 900f))
        assertEquals(-10_000L, TapZones.skipMs(TapZone.LEFT))
        assertEquals(10_000L, TapZones.skipMs(TapZone.RIGHT))
    }

    @Test
    fun middleThirdAndBoundariesDoNothing() {
        assertEquals(TapZone.CENTER, TapZones.zone(300f, 900f))
        assertEquals(TapZone.CENTER, TapZones.zone(450f, 900f))
        assertEquals(TapZone.CENTER, TapZones.zone(600f, 900f))
        assertEquals(0L, TapZones.skipMs(TapZone.CENTER))
        assertEquals(TapZone.CENTER, TapZones.zone(10f, 0f))
    }

    @Test
    fun skipTargetStaysInsideTheVideo() {
        assertEquals(0L, TapZones.target(4_000, -10_000, 60_000))
        assertEquals(60_000L, TapZones.target(55_000, 10_000, 60_000))
        assertEquals(65_000L, TapZones.target(55_000, 10_000, -1))
        assertEquals(20_000L, TapZones.target(30_000, -10_000, 60_000))
    }

    @Test
    fun backendBadgeAndSwitchTarget() {
        assertEquals("VLC", backendLabel(BackendKind.VLC))
        assertEquals("ExoPlayer", backendLabel(BackendKind.EXO))
        assertEquals(BackendKind.EXO, otherBackend(BackendKind.VLC))
        assertEquals(BackendKind.VLC, otherBackend(BackendKind.EXO))
    }
}
