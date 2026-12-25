package com.shinibourne.dutchman.playback

import com.shinibourne.dutchman.ui.player.BufferingState
import com.shinibourne.dutchman.ui.screens.PlayerPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerPolicyTest {
    @Test
    fun bufferingOverlayFollowsBackendState() {
        assertTrue(PlayerPolicy.showBuffering(BufferingState.BUFFERING, blockedByError = false, resumePromptOpen = false))
        assertFalse(PlayerPolicy.showBuffering(BufferingState.READY, blockedByError = false, resumePromptOpen = false))
        assertFalse(PlayerPolicy.showBuffering(BufferingState.IDLE, blockedByError = false, resumePromptOpen = false))
        assertFalse(PlayerPolicy.showBuffering(BufferingState.ENDED, blockedByError = false, resumePromptOpen = false))
    }

    @Test
    fun bufferingOverlayHiddenBehindErrorsAndResumePrompt() {
        assertFalse(PlayerPolicy.showBuffering(BufferingState.BUFFERING, blockedByError = true, resumePromptOpen = false))
        assertFalse(PlayerPolicy.showBuffering(BufferingState.BUFFERING, blockedByError = false, resumePromptOpen = true))
    }

    @Test
    fun recognisesEnglishTags() {
        assertTrue(PlayerPolicy.isEnglish("en"))
        assertTrue(PlayerPolicy.isEnglish("eng"))
        assertTrue(PlayerPolicy.isEnglish("en-US"))
        assertTrue(PlayerPolicy.isEnglish("EN_gb"))
        assertFalse(PlayerPolicy.isEnglish("ja"))
        assertFalse(PlayerPolicy.isEnglish(null))
    }

    @Test
    fun foreignAudioDefaultsToEnglishSubs() {
        assertTrue(PlayerPolicy.shouldDefaultToEnglishSubs("ja"))
        assertTrue(PlayerPolicy.shouldDefaultToEnglishSubs("fr-CA"))
        assertTrue(PlayerPolicy.shouldDefaultToEnglishSubs("kor"))
    }

    @Test
    fun englishOrUnlabelledAudioLeavesSubsAlone() {
        assertFalse(PlayerPolicy.shouldDefaultToEnglishSubs("en"))
        assertFalse(PlayerPolicy.shouldDefaultToEnglishSubs("eng"))
        assertFalse(PlayerPolicy.shouldDefaultToEnglishSubs(null))
        assertFalse(PlayerPolicy.shouldDefaultToEnglishSubs(""))
        assertFalse(PlayerPolicy.shouldDefaultToEnglishSubs("und"))
        assertFalse(PlayerPolicy.shouldDefaultToEnglishSubs("mul"))
    }
}
