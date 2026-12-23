/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.data.network

import okhttp3.Dns
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

class IPv4OnlyDnsTest {

    @Test
    fun `lookup returns only IPv4 on dual-stack networks to avoid IPv6 bot-check races`() {
        val ipv6 = InetAddress.getByName("2001:db8::1")
        val ipv4 = InetAddress.getByName("192.0.2.1")
        val delegate = Dns { listOf(ipv6, ipv4) }

        val result = IPv4OnlyDns(delegate).lookup("www.youtube.com")

        assertEquals(1, result.size)
        assertTrue(result[0] is Inet4Address)
    }

    @Test
    fun `lookup preserves IPv6 addresses when network is IPv6-only`() {
        val ipv6 = InetAddress.getByName("2001:db8::1")
        val delegate = Dns { listOf(ipv6) }

        val result = IPv4OnlyDns(delegate).lookup("www.youtube.com")

        assertEquals(1, result.size)
        assertTrue(result[0] is Inet6Address)
    }
}
