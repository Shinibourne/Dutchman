package com.shinibourne.dutchman.player

import com.shinibourne.dutchman.ui.player.BackendKind
import com.shinibourne.dutchman.ui.player.BackendMemory
import com.shinibourne.dutchman.ui.player.BackendPolicy
import com.shinibourne.dutchman.ui.player.FailureAction
import com.shinibourne.dutchman.ui.player.FailureReason
import com.shinibourne.dutchman.ui.player.PlayerMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BackendPolicyTest {
    @Test
    fun autoStartsWithExoWhenDeviceCanDecode() {
        assertEquals(BackendKind.EXO, BackendPolicy.initialBackend(PlayerMode.AUTO, exoCanPlay = true, remembered = null))
    }

    @Test
    fun autoStartsWithVlcWhenDeviceLacksDecoder() {
        assertEquals(BackendKind.VLC, BackendPolicy.initialBackend(PlayerMode.AUTO, exoCanPlay = false, remembered = null))
    }

    @Test
    fun animeStartsInVlcInAutoOnly() {
        assertEquals(
            BackendKind.VLC,
            BackendPolicy.initialBackend(PlayerMode.AUTO, exoCanPlay = true, remembered = null, isAnime = true)
        )
        assertEquals(
            BackendKind.EXO,
            BackendPolicy.initialBackend(PlayerMode.EXO_ONLY, exoCanPlay = true, remembered = null, isAnime = true)
        )
    }

    @Test
    fun rememberedBackendWinsInAuto() {
        assertEquals(
            BackendKind.VLC,
            BackendPolicy.initialBackend(PlayerMode.AUTO, exoCanPlay = true, remembered = BackendKind.VLC)
        )
        assertEquals(
            BackendKind.EXO,
            BackendPolicy.initialBackend(PlayerMode.AUTO, exoCanPlay = false, remembered = BackendKind.EXO)
        )
    }

    @Test
    fun debugModesIgnoreCapsAndMemory() {
        assertEquals(
            BackendKind.EXO,
            BackendPolicy.initialBackend(PlayerMode.EXO_ONLY, exoCanPlay = false, remembered = BackendKind.VLC)
        )
        assertEquals(
            BackendKind.VLC,
            BackendPolicy.initialBackend(PlayerMode.VLC_ONLY, exoCanPlay = true, remembered = BackendKind.EXO)
        )
    }

    @Test
    fun exoDecoderOrFormatFailureSwitchesToVlc() {
        assertEquals(
            FailureAction.SWITCH_TO_VLC,
            BackendPolicy.onFatalError(PlayerMode.AUTO, BackendKind.EXO, FailureReason.DECODER)
        )
        assertEquals(
            FailureAction.SWITCH_TO_VLC,
            BackendPolicy.onFatalError(PlayerMode.AUTO, BackendKind.EXO, FailureReason.FORMAT)
        )
    }

    @Test
    fun vlcFailureShowsFormatOverlay() {
        assertEquals(
            FailureAction.SHOW_FORMAT_ERROR,
            BackendPolicy.onFatalError(PlayerMode.AUTO, BackendKind.VLC, FailureReason.FORMAT)
        )
        assertEquals(
            FailureAction.SHOW_FORMAT_ERROR,
            BackendPolicy.onFatalError(PlayerMode.VLC_ONLY, BackendKind.VLC, FailureReason.DECODER)
        )
    }

    @Test
    fun exoOnlyModeNeverSwitches() {
        assertEquals(
            FailureAction.SHOW_FORMAT_ERROR,
            BackendPolicy.onFatalError(PlayerMode.EXO_ONLY, BackendKind.EXO, FailureReason.DECODER)
        )
    }

    @Test
    fun otherFailuresKeepTheGenericRetryOverlay() {
        BackendKind.values().forEach { kind ->
            assertEquals(
                FailureAction.SHOW_PLAYBACK_ERROR,
                BackendPolicy.onFatalError(PlayerMode.AUTO, kind, FailureReason.OTHER)
            )
        }
    }

    @Test
    fun fullSequenceExoThenVlcThenError() {
        // Exo is tried first, hands over once, and the second failure ends on the overlay.
        val first = BackendPolicy.initialBackend(PlayerMode.AUTO, exoCanPlay = true, remembered = null)
        assertEquals(BackendKind.EXO, first)
        assertEquals(FailureAction.SWITCH_TO_VLC, BackendPolicy.onFatalError(PlayerMode.AUTO, first, FailureReason.DECODER))
        assertEquals(
            FailureAction.SHOW_FORMAT_ERROR,
            BackendPolicy.onFatalError(PlayerMode.AUTO, BackendKind.VLC, FailureReason.FORMAT)
        )
    }

    @Test
    fun memoryIsPerInfoHashAndFile() {
        val memory = BackendMemory()
        assertNull(memory.get("ABC", 1))
        memory.record("ABC", 1, BackendKind.VLC)
        assertEquals(BackendKind.VLC, memory.get("abc", 1))
        assertNull(memory.get("abc", 2))
        assertNull(memory.get("abc", null))
        memory.record("abc", null, BackendKind.EXO)
        assertEquals(BackendKind.EXO, memory.get("ABC", null))
        assertEquals(BackendKind.VLC, memory.get("abc", 1))
    }

    @Test
    fun memoryOverwritesWithLatestWorkingBackend() {
        val memory = BackendMemory()
        memory.record("h", 0, BackendKind.EXO)
        memory.record("h", 0, BackendKind.VLC)
        assertEquals(BackendKind.VLC, memory.get("h", 0))
    }
}
