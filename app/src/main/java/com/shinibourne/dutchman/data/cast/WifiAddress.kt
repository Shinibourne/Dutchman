package com.shinibourne.dutchman.data.cast

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import java.net.Inet4Address

/** This phone's IPv4 address on the Wi-Fi network, from ConnectivityManager (not the deprecated WifiManager info). */
object WifiAddress {
    /** Null without Wi-Fi (or without an IPv4 address on it). */
    @Suppress("DEPRECATION")
    fun find(context: Context): Inet4Address? {
        val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return null
        val active = cm.activeNetwork
        fromNetwork(cm, active)?.let { return it }
        // A VPN can be the active network while Wi-Fi is still up underneath.
        for (network in cm.allNetworks) {
            if (network == active) continue
            fromNetwork(cm, network)?.let { return it }
        }
        return null
    }

    private fun fromNetwork(cm: ConnectivityManager, network: Network?): Inet4Address? {
        network ?: return null
        val caps = cm.getNetworkCapabilities(network) ?: return null
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return null
        val props = cm.getLinkProperties(network) ?: return null
        return props.linkAddresses
            .map { it.address }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { !it.isLoopbackAddress && !it.isLinkLocalAddress }
    }
}
