package ai.nexa.personal.ai

import okhttp3.Dns
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress

/**
 * IPv4-first DNS for every NEXA HTTP/WebSocket client.
 *
 * Indian 5G carriers hand out a broken IPv6 path often enough that a dual-stack client stalls
 * inside the TLS handshake until the read timeout fires, which the owner sees as
 * "SocketTimeoutException: timeout" on a perfectly healthy connection. Resolving IPv4 first
 * (IPv6 kept as the fallback) removes that stall without losing IPv6 on networks that work.
 */
object NexaDns {
    val ipv4First: Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val resolved = Dns.SYSTEM.lookup(hostname)
            val v4 = resolved.filterIsInstance<Inet4Address>()
            val v6 = resolved.filterIsInstance<Inet6Address>()
            val other = resolved.filter { it !is Inet4Address && it !is Inet6Address }
            return v4 + other + v6
        }
    }
}
