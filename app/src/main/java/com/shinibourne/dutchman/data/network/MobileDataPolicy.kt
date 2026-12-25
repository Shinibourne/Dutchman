package com.shinibourne.dutchman.data.network

/** Whether to ask before using mobile data. */
object MobileDataPolicy {
    fun shouldAsk(metered: Boolean, warnOn: Boolean, accepted: Boolean): Boolean = metered && warnOn && !accepted

    /**
     * Android reports most VPNs as metered even over Wi-Fi, so with a VPN on, the network underneath decides.
     */
    fun isMetered(activeMetered: Boolean, vpn: Boolean, unmeteredUnderneath: Boolean): Boolean =
        activeMetered && !(vpn && unmeteredUnderneath)
}

/** "Stream anyway": holds until the process ends or the phone is back on an unmetered network. */
class MobileDataConsent {
    @Volatile
    var accepted: Boolean = false
        private set

    fun accept() {
        accepted = true
    }

    fun onNetwork(metered: Boolean) {
        if (!metered) accepted = false
    }
}
