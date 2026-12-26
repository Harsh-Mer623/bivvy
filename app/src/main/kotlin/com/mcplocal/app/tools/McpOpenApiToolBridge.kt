package com.mcplocal.app.tools

import com.google.ai.edge.litertlm.OpenApiTool
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.mcplocal.app.mcp.McpManager
import com.mcplocal.app.mcp.McpToolRef
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject as KJsonObject

/**
 * Wraps one connected MCP tool as a LiteRT-LM [OpenApiTool]. One instance
 * per tool, rebuilt whenever `McpManager.states` changes (MCP tools are
 * dynamic — unlike built-in tools they can't be `@Tool`-annotated at
 * compile time, which is exactly what [OpenApiTool] is for).
 */
class McpOpenApiToolBridge(
    private val toolRef: McpToolRef,
    private val mcpManager: McpManager,
) : OpenApiTool {

    /**
     * The model sees a short description and a slim schema (see [McpToolBudget]) — the server's
     * full, cloud-sized text would not fit the on-device context window. The source server is
     * still named in the description: the model otherwise can't tell an MCP tool from a built-in.
     */
    override fun getToolDescriptionJsonString(): String =
        McpToolBudget.describe(toolRef, toolRef.inputSchema.toGson()).toString()

    /** Size of what the model will see, used to fit tools into the context budget. */
    fun describedSize(): Int = getToolDescriptionJsonString().length

    override fun execute(paramsJsonString: String): String {
        val arguments = try {
            if (paramsJsonString.isBlank()) {
                KJsonObject(emptyMap())
            } else {
                Json.parseToJsonElement(paramsJsonString) as? KJsonObject ?: KJsonObject(emptyMap())
            }
        } catch (e: Exception) {
            // A malformed argument string from the model must come back as a tool error, not an exception.
            return "error: invalid tool arguments (${e.message?.take(120)})"
        }
        // OpenApiTool.execute is synchronous by contract; the underlying MCP
        // call is suspend, so this bridges with a blocking wait. Tool calls
        // already run off the main thread inside the agent loop (see
        // ChatViewModel), so this never blocks the UI.
        return runBlocking {
            mcpManager.callTool(toolRef.qualifiedName, arguments).getOrElse { "error: ${it.message}" }
        }
    }
}

/** Round-trips a kotlinx.serialization ToolSchema through text into a Gson JsonObject. */
private fun ToolSchema.toGson(): JsonObject =
    JsonParser.parseString(Json.encodeToString(ToolSchema.serializer(), this)).asJsonObject
