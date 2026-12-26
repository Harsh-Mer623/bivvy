package com.mcplocal.app.ui.servers

import com.mcplocal.app.mcp.McpServer
import com.mcplocal.app.mcp.McpServerState
import com.mcplocal.app.mcp.sanitizeLoaded
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ServersScreenLogicTest {
    private val enabled = McpServer(name = "A", url = "https://a.example.com/mcp")

    @Test fun `enabled server with no result yet is connecting, never not-connected`() {
        assertEquals(ConnectionKind.Connecting, connectionKind(null, enabled))
        assertEquals(ConnectionKind.Connecting, connectionKind(McpServerState(enabled), enabled))
    }

    @Test fun `states map to kinds`() {
        assertEquals(ConnectionKind.Connected, connectionKind(McpServerState(enabled, connected = true), enabled))
        assertEquals(ConnectionKind.Failed, connectionKind(McpServerState(enabled, error = "x"), enabled))
        assertEquals(ConnectionKind.Reconnecting, connectionKind(McpServerState(enabled, error = "x", reconnecting = true, reconnectAttempt = 2), enabled))
        assertEquals(ConnectionKind.Off, connectionKind(McpServerState(enabled, connected = true), enabled.copy(enabled = false)))
    }

    @Test fun `tool names read as words`() {
        assertEquals("Get current weather", humanizeToolName("get_current_weather"))
        assertEquals("Search docs", humanizeToolName("searchDocs"))
        assertEquals("Read wiki structure", humanizeToolName("read-wiki-structure"))
    }

    @Test fun `loaded servers get defaults back and broken ones are dropped`() {
        val gson = com.google.gson.Gson()
        val old = gson.fromJson("""{"name":"Old","url":"https://a.example.com/mcp"}""", McpServer::class.java)
        val fixed = sanitizeLoaded(old)!!
        assertEquals(emptyMap<String, String>(), fixed.headers)
        assertEquals(emptyList<String>(), fixed.args)
        assertNull(sanitizeLoaded(gson.fromJson("""{"name":"NoTarget"}""", McpServer::class.java)))
        assertNull(sanitizeLoaded(gson.fromJson("""{"url":"https://a.example.com/mcp"}""", McpServer::class.java)))
    }
}
