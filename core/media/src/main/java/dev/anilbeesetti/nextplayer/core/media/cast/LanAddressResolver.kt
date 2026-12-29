package dev.anilbeesetti.nextplayer.core.media.cast

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * Resolves the device's active LAN IPv4 address.
 *
 * Prefers the active Wi-Fi / Ethernet network reported by [ConnectivityManager] to avoid picking
 * VPN (`tun0`), Wi-Fi Direct (`p2p0`), hotspot (`swlan0`), or cellular interfaces.
 */
object LanAddressResolver {

    fun findLocalIpv4Address(context: Context? = null): String? {
        if (context != null) {
            findViaConnectivityManager(context)?.let { return it }
        }
        return findViaNetworkInterfaces()
    }

    private fun findViaConnectivityManager(context: Context): String? = runCatching {
        val cm = context.applicationContext
            .getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return null

        val candidateNetworks = buildList {
            cm.activeNetwork?.let { add(it) }
            cm.allNetworks.forEach { if (it !in this) add(it) }
        }

        for (network in candidateNetworks) {
            val caps = cm.getNetworkCapabilities(network) ?: continue
            val isLan = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            if (!isLan) continue

            val linkProps = cm.getLinkProperties(network) ?: continue
            val ipv4 = linkProps.linkAddresses
                .map { it.address }
                .filterIsInstance<Inet4Address>()
                .firstOrNull {
                    !it.isLoopbackAddress && !it.isLinkLocalAddress &&
                        it.isSiteLocalAddress
                }
                ?.hostAddress
            if (!ipv4.isNullOrBlank()) return ipv4
        }
        null
    }.getOrNull()

    private fun findViaNetworkInterfaces(): String? {
        val interfaces = runCatching { NetworkInterface.getNetworkInterfaces()?.toList() }
            .getOrNull()
            .orEmpty()

        var fallback: String? = null
        for (iface in interfaces) {
            if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
            val name = iface.name.lowercase()
            if (IGNORED_INTERFACE_PREFIXES.any { name.startsWith(it) }) {
                continue
            }

            val ipv4 = iface.inetAddresses.toList()
                .filterIsInstance<Inet4Address>()
                .firstOrNull {
                    !it.isLoopbackAddress && !it.isLinkLocalAddress &&
                        it.isSiteLocalAddress
                }
                ?.hostAddress
                ?: continue

            if (name.startsWith("wlan") || name.startsWith("eth") || name.startsWith("en")) {
                return ipv4
            }
            if (fallback == null) {
                fallback = ipv4
            }
        }
        return fallback
    }

    private val IGNORED_INTERFACE_PREFIXES = listOf(
        "rmnet",
        "ccmni",
        "tun",
        "tap",
        "ppp",
        "p2p",
        "swlan",
        "ap",
        "dummy",
        "v4-",
        "lo",
    )
}
