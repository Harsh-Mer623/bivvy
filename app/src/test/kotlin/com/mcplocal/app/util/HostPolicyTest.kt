package com.mcplocal.app.util

import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HostPolicyTest {

    private fun ip(vararg octets: Int): InetAddress =
        InetAddress.getByAddress(ByteArray(octets.size) { octets[it].toByte() })

    @Test
    fun `private, loopback, link-local and CGNAT IPv4 are private`() {
        listOf(
            ip(127, 0, 0, 1), ip(10, 1, 2, 3), ip(172, 16, 0, 1), ip(172, 31, 255, 255), ip(192, 168, 1, 1),
            ip(169, 254, 169, 254), ip(100, 64, 0, 1), ip(100, 127, 255, 254), ip(0, 0, 0, 0),
        ).forEach { assertTrue("$it", HostPolicy.isPrivateAddress(it)) }
    }

    @Test
    fun `public IPv4 is not private`() {
        listOf(ip(8, 8, 8, 8), ip(1, 1, 1, 1), ip(172, 32, 0, 1), ip(172, 15, 0, 1), ip(100, 63, 0, 1), ip(100, 128, 0, 1))
            .forEach { assertFalse("$it", HostPolicy.isPrivateAddress(it)) }
    }

    @Test
    fun `IPv6 loopback, unique-local and link-local are private, global is not`() {
        val loopback = InetAddress.getByName("::1")
        val ula = InetAddress.getByAddress(ByteArray(16).also { it[0] = 0xFD.toByte() })
        val linkLocal = InetAddress.getByName("fe80::1")
        val global = InetAddress.getByAddress(ByteArray(16).also { it[0] = 0x20; it[1] = 0x01; it[15] = 1 })
        assertTrue(HostPolicy.isPrivateAddress(loopback))
        assertTrue(HostPolicy.isPrivateAddress(ula))
        assertTrue(HostPolicy.isPrivateAddress(linkLocal))
        assertFalse(HostPolicy.isPrivateAddress(global))
    }

    @Test
    fun `local host names are recognised without DNS`() {
        listOf("localhost", "printer.local", "nas.lan", "router", "foo.internal", "LOCALHOST.").forEach {
            assertTrue(it, HostPolicy.isLocalHostName(it))
        }
        assertFalse(HostPolicy.isLocalHostName("example.com"))
    }

    @Test
    fun `a public name that resolves to a private address is private`() {
        assertTrue(HostPolicy.resolvesToPrivate("evil.example.com", resolver = { listOf(ip(192, 168, 0, 10)) }))
        assertTrue(HostPolicy.resolvesToPrivate("mixed.example.com", resolver = { listOf(ip(8, 8, 8, 8), ip(10, 0, 0, 1)) }))
        assertFalse(HostPolicy.resolvesToPrivate("example.com", resolver = { listOf(ip(93, 184, 216, 34)) }))
    }

    @Test
    fun `an unresolvable host is not reported as private`() {
        assertFalse(HostPolicy.resolvesToPrivate("nope.example.com", resolver = { throw java.net.UnknownHostException() }))
    }

    @Test
    fun `hostOf and schemeOf parse urls`() {
        assertEquals("example.com", HostPolicy.hostOf("https://Example.com/a?b=c"))
        assertEquals("https", HostPolicy.schemeOf("HTTPS://example.com"))
        assertEquals(null, HostPolicy.hostOf("not a url"))
    }
}
