package com.mcplocal.app.util

import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI

/**
 * Network-destination rules shared by the model's web tools and the MCP HTTP
 * transport.
 *
 * Why this exists: Ktor's CIO engine opens raw sockets, so Android's
 * `usesCleartextTraffic` / network-security-config does NOT apply to it — the
 * app has to enforce "https only" and "don't let model-supplied URLs reach the
 * user's LAN or the phone itself" on its own. A web page the model reads can
 * contain injected instructions ("fetch http://192.168.1.1/..."), so
 * destinations chosen by the model are never allowed to be private.
 */
internal object HostPolicy {

    /** True for loopback, link-local, RFC1918/ULA, CGNAT, multicast, "any" and IPv4-mapped forms of those. */
    fun isPrivateAddress(address: InetAddress): Boolean {
        if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
            address.isSiteLocalAddress || address.isMulticastAddress
        ) {
            return true
        }
        val bytes = address.address
        return when (address) {
            is Inet4Address -> isPrivateV4(bytes)
            is Inet6Address -> {
                val first = bytes[0].toInt() and 0xFF
                // fc00::/7 unique-local addresses
                if (first and 0xFE == 0xFC) return true
                // ::ffff:a.b.c.d (IPv4-mapped) is normalised to Inet4Address by the JDK, but be defensive.
                val mapped = bytes.copyOfRange(0, 10).all { it == 0.toByte() } &&
                    bytes[10] == 0xFF.toByte() && bytes[11] == 0xFF.toByte()
                mapped && isPrivateV4(bytes.copyOfRange(12, 16))
            }
            else -> true
        }
    }

    private fun isPrivateV4(bytes: ByteArray): Boolean {
        val a = bytes[0].toInt() and 0xFF
        val b = bytes[1].toInt() and 0xFF
        return a == 0 || a == 10 || a == 127 ||
            (a == 100 && b in 64..127) || // CGNAT 100.64.0.0/10 (also Tailscale)
            (a == 169 && b == 254) ||
            (a == 172 && b in 16..31) ||
            (a == 192 && b == 168) ||
            a >= 224
    }

    /** Names that are local by convention, decided without any DNS lookup. */
    fun isLocalHostName(host: String): Boolean {
        val h = host.trim().trimEnd('.').lowercase()
        return h == "localhost" || h.endsWith(".localhost") || h.endsWith(".local") ||
            h.endsWith(".internal") || h.endsWith(".lan") || h.endsWith(".home.arpa") ||
            !h.contains('.') && !h.contains(':') // single-label names resolve only on the local network
    }

    /**
     * Resolves [host] and reports whether any of its addresses is private.
     * An unresolvable host reports false: the connection will fail by itself
     * and the caller shows that error, which is more useful than a policy one.
     * Blocking; call off the main thread.
     */
    fun resolvesToPrivate(
        host: String,
        resolver: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() },
    ): Boolean {
        if (isLocalHostName(host)) return true
        val addresses = try {
            resolver(host.removePrefix("[").removeSuffix("]"))
        } catch (_: Exception) {
            return false
        }
        return addresses.any(::isPrivateAddress)
    }

    /** Lower-cased host of [url] or null if it is not an absolute URL with a host. */
    fun hostOf(url: String): String? = try {
        URI(url.trim()).host?.lowercase()?.takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }

    fun schemeOf(url: String): String? = try {
        URI(url.trim()).scheme?.lowercase()
    } catch (_: Exception) {
        null
    }
}
