package com.mcplocal.app.tools

import com.google.gson.JsonParser
import com.mcplocal.app.mcp.McpManager
import com.mcplocal.app.mcp.McpToolRef
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.whenever

class McpOpenApiToolBridgeTest {

    private val toolRef = McpToolRef(
        qualifiedName = "acme__get_price",
        description = "Get the current price of a stock",
        // ToolSchema's public constructor has no `type` param — `type` is fixed
        // to "object" internally (a ToolSchema always describes a JSON object).
        inputSchema = ToolSchema(),
        serverName = "acme",
        toolName = "get_price",
    )

    @Test
    fun `description JSON exposes the qualified name and the MCP-provided schema`() {
        val bridge = McpOpenApiToolBridge(toolRef, mock(McpManager::class.java))

        val description = JsonParser.parseString(bridge.getToolDescriptionJsonString()).asJsonObject

        assertEquals("acme__get_price", description.get("name").asString)
        // Tagged with its source so the model can tell MCP tools apart from built-ins
        // (previously it couldn't, and would call a built-in tool "an MCP tool").
        assertEquals(
            "[From MCP server \"acme\"] Get the current price of a stock",
            description.get("description").asString,
        )
        assertTrue(description.has("parameters"))
        assertEquals("object", description.getAsJsonObject("parameters").get("type").asString)
    }

    @Test
    fun `execute forwards to McpManager using the qualified name and returns the text result`() = runBlocking {
        val manager = mock(McpManager::class.java)
        whenever(manager.callTool(eq("acme__get_price"), any())).thenReturn(Result.success("42.10"))
        val bridge = McpOpenApiToolBridge(toolRef, manager)

        val result = bridge.execute("""{"symbol":"ACME"}""")

        assertEquals("42.10", result)
    }

    @Test
    fun `execute surfaces a readable error instead of throwing when the call fails`() = runBlocking {
        val manager = mock(McpManager::class.java)
        whenever(manager.callTool(eq("acme__get_price"), any()))
            .thenReturn(Result.failure(IllegalStateException("Server 'acme' is not connected")))
        val bridge = McpOpenApiToolBridge(toolRef, manager)

        val result = bridge.execute("{}")

        assertEquals("error: Server 'acme' is not connected", result)
    }
}
