package com.mcplocal.app.mcp

import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpPolicyTest {

    private val publicIp = InetAddress.getByAddress(byteArrayOf(93.toByte(), 184.toByte(), 216.toByte(), 34))
    private val lanIp = InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 20))

    @Test
    fun `short tool results are untouched`() {
        assertEquals("ok", capToolResult("ok"))
    }

    @Test
    fun `long tool results are capped and say so`() {
        val result = capToolResult("x".repeat(MAX_TOOL_RESULT_CHARS + 500))
        assertTrue(result.startsWith("x".repeat(MAX_TOOL_RESULT_CHARS)))
        assertTrue(result.contains("truncated"))
        assertTrue(result.length < MAX_TOOL_RESULT_CHARS + 120)
    }

    @Test
    fun `https servers are always allowed`() {
        assertNull(checkHttpUrlAllowed("https://mcp.example.com/mcp", resolver = { listOf(publicIp) }))
    }

    @Test
    fun `plain http is allowed only on the local network`() {
        assertNull(checkHttpUrlAllowed("http://192.168.1.20:8080/mcp", resolver = { listOf(lanIp) }))
        assertNull(checkHttpUrlAllowed("http://localhost:3000/mcp", resolver = { listOf(lanIp) }))
        assertNotNull(checkHttpUrlAllowed("http://mcp.example.com/mcp", resolver = { listOf(publicIp) }))
    }

    @Test
    fun `odd schemes and hostless urls are rejected`() {
        assertNotNull(checkHttpUrlAllowed("file:///etc/passwd"))
        assertNotNull(checkHttpUrlAllowed("ws://example.com"))
        assertNotNull(checkHttpUrlAllowed("nonsense"))
    }
}
