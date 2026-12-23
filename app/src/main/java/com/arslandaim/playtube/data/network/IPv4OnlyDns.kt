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
 * Custom DNS resolver that prefers IPv4 strictly on dual-stack networks while keeping automatic
 * IPv6 fallback on IPv6-only / NAT64 networks.
 *
 * Why:
 * - On dual-stack Wi-Fi networks, allowing OkHttp Happy Eyeballs (`fastFallback`) to race onto
 *   temporary consumer IPv6 addresses frequently triggers YouTube's IP-based bot check
 *   (`SignInConfirmNotBotException`, see TeamNewPipe/NewPipe#12146 & #13332).
 * - Returning only IPv4 when at least one IPv4 record exists prevents accidental IPv6 bot blocks,
 *   while falling back to `allAddresses` when `ipv4Addresses.isEmpty()` keeps IPv6-only/NAT64
 *   networks working without `UnknownHostException`.
 */
class IPv4OnlyDns(
    private val delegate: Dns = Dns.SYSTEM
) : Dns {
    override fun lookup(hostname: String): List<InetAddress> {
        val allAddresses = delegate.lookup(hostname)
        val ipv4Addresses = allAddresses.filterIsInstance<Inet4Address>()
        if (ipv4Addresses.isNotEmpty()) {
            return ipv4Addresses
        }
        val ipv6Addresses = allAddresses.filterIsInstance<Inet6Address>()
        val otherAddresses = allAddresses.filter { it !is Inet4Address && it !is Inet6Address }
        return ipv6Addresses + otherAddresses
    }
}
