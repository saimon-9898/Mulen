package app.yokai.reader.server

import java.net.Inet4Address
import java.net.NetworkInterface

object NetworkUtils {
    fun getLocalIpv4Address(): String {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            // Prefer wlan / wifi interface first
            val candidates = interfaces
                .filter { it.isUp && !it.isLoopback && !it.isVirtual }
                .sortedByDescending {
                    val n = it.name.lowercase()
                    when {
                        n.startsWith("wlan") -> 3
                        n.startsWith("eth") -> 2
                        n.startsWith("en") -> 2
                        else -> 1
                    }
                }
            for (iface in candidates) {
                for (addr in iface.inetAddresses.toList()) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                        addr.hostAddress?.let { return it }
                    }
                }
            }
            "127.0.0.1"
        } catch (_: Exception) {
            "127.0.0.1"
        }
    }
}
