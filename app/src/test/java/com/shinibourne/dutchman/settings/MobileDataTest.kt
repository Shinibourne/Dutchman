package com.shinibourne.dutchman.settings

import com.shinibourne.dutchman.data.network.MobileDataConsent
import com.shinibourne.dutchman.data.network.MobileDataPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MobileDataTest {
    @Test fun asksOnlyWhenMeteredOnAndNotAccepted() {
        for (metered in listOf(true, false)) for (on in listOf(true, false)) for (accepted in listOf(true, false)) {
            assertEquals(metered && on && !accepted, MobileDataPolicy.shouldAsk(metered, on, accepted))
        }
    }

    @Test fun aVpnOverWifiIsNotMobileData() {
        assertFalse(MobileDataPolicy.isMetered(activeMetered = true, vpn = true, unmeteredUnderneath = true))
        assertTrue(MobileDataPolicy.isMetered(activeMetered = true, vpn = true, unmeteredUnderneath = false))
        assertTrue(MobileDataPolicy.isMetered(activeMetered = true, vpn = false, unmeteredUnderneath = true))
        assertFalse(MobileDataPolicy.isMetered(activeMetered = false, vpn = false, unmeteredUnderneath = false))
    }

    @Test fun consentEndsOnAnUnmeteredNetwork() {
        val consent = MobileDataConsent()
        consent.accept()
        consent.onNetwork(metered = true)
        assertTrue(consent.accepted)
        consent.onNetwork(metered = false)
        assertFalse(consent.accepted)
    }
}
