package com.shinibourne.dutchman.data.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import com.shinibourne.dutchman.data.settings.LiveSettings

/** The one mobile-data check, shared by everything that starts a stream or talks to peers. */
object MobileData {
    private val consent = MobileDataConsent()

    /** Watches the default network, so consent ends as soon as the phone is back on an unmetered one. */
    fun watch(context: Context) {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return
        runCatching {
            manager.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                    consent.onNetwork(!capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
                }
            })
        }
    }

    fun shouldAsk(context: Context): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val metered = isMetered(manager)
        consent.onNetwork(metered)
        return MobileDataPolicy.shouldAsk(metered, LiveSettings.warnOnMobileData, consent.accepted)
    }

    fun accept() = consent.accept()

    private fun isMetered(manager: ConnectivityManager): Boolean {
        if (!manager.isActiveNetworkMetered) return false
        val vpn = manager.getNetworkCapabilities(manager.activeNetwork)
            ?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        return MobileDataPolicy.isMetered(true, vpn, vpn && hasUnmeteredNetwork(manager))
    }

    /** A connected, unmetered network that isn't a VPN: what a VPN runs over when the phone is on Wi-Fi. */
    @Suppress("DEPRECATION") // the callback-based replacement can't answer synchronously
    private fun hasUnmeteredNetwork(manager: ConnectivityManager): Boolean = manager.allNetworks.any { network ->
        val capabilities = manager.getNetworkCapabilities(network) ?: return@any false
        capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) &&
            !capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
    }
}
