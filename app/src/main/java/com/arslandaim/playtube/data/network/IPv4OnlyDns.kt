/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.network

import okhttp3.Dns
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/**
 * Custom DNS resolver that prefers IPv4 addresses while preserving IPv6 addresses as fallback.
 *
 * Why we preserve IPv6 instead of dropping it:
 * - On devices with broken IPv6 routing (e.g., some Xiaomi/MIUI builds), trying IPv4 first avoids stalls.
 * - On European dual-stack / DS-Lite / NAT64 networks, keeping IPv6 allows OkHttp's RFC 8305
 *   Happy Eyeballs (`fastFallback(true)`) to fall back to IPv6 whenever CGNAT IPv4 fails or throttles.
 */
class IPv4OnlyDns(
    private val delegate: Dns = Dns.SYSTEM
) : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val allAddresses = delegate.lookup(hostname)
        val ipv4Addresses = allAddresses.filterIsInstance<Inet4Address>()
        val ipv6Addresses = allAddresses.filterIsInstance<Inet6Address>()
        val otherAddresses = allAddresses.filter { it !is Inet4Address && it !is Inet6Address }

        return ipv4Addresses + ipv6Addresses + otherAddresses
    }
}
