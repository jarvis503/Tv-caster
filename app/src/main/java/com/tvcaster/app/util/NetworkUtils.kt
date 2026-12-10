package com.tvcaster.app.util

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Locale

object NetworkUtils {
    private val hotspotInterfacePrefixes = listOf("wlan", "ap", "swlan", "softap", "wifi")

    fun isOnWifi(context: Context): Boolean {
        return findLocalWifiIp(context) != null
    }

    /**
     * Returns the phone's IPv4 address on the active Wi-Fi network, or the local AP/hotspot
     * IPv4 address when tethering so the TV can reach the phone proxy.
     */
    fun findLocalWifiIp(context: Context): String? {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        if (cm != null) {
            @Suppress("DEPRECATION")
            val networks = cm.allNetworks.toList().ifEmpty {
                listOfNotNull(cm.activeNetwork)
            }
            for (network in networks) {
                val caps = cm.getNetworkCapabilities(network) ?: continue
                if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) continue
                val linkProps = cm.getLinkProperties(network) ?: continue
                val v4 = linkProps.linkAddresses
                    .map { it.address }
                    .filterIsInstance<Inet4Address>()
                    .firstOrNull { !it.isLoopbackAddress }
                if (v4 != null) return v4.hostAddress
            }
        }

        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            interfaces
                .filter { iface ->
                    iface.isUp && !iface.isLoopback &&
                        hotspotInterfacePrefixes.any {
                            iface.name.lowercase(Locale.ROOT).startsWith(it)
                        }
                }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .firstOrNull { !it.isLoopbackAddress && it.isSiteLocalAddress }
                ?.hostAddress
        }.getOrNull()
    }
}
