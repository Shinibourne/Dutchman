package com.shinibourne.dutchman.presentation

import com.shinibourne.dutchman.ui.screens.HeroPick
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HeroPickTest {
    @Test fun firstTitleWithAWideImageWins() {
        assertEquals(1, HeroPick.of(listOf(1, 2, 3)) { true })
        assertEquals(3, HeroPick.of(listOf(1, 2, 3)) { it == 3 })
    }

    @Test fun fallsBackToTheFirstRatherThanADeepOne() {
        assertEquals(1, HeroPick.of(listOf(1, 2, 3)) { false })
        assertEquals(1, HeroPick.of((1..20).toList()) { it == 15 })
        assertNull(HeroPick.of(emptyList<Int>()) { true })
    }
}
