package com.mcplocal.app.tools

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.mcplocal.app.mcp.McpToolRef

/**
 * MCP servers describe their tools for big cloud models: one real weather server sends
 * 11 tools totalling ~160,000 characters (~46,000 tokens) of schema, while the on-device
 * model's whole context window is 8,192 tokens. Passing that through makes every turn
 * fail. These helpers shrink what the model sees — never what is sent to the server: the
 * model gets short descriptions and slim schemas, the real arguments it produces are
 * forwarded unchanged.
 */
object McpToolBudget {

    /** Total characters of tool description the MCP servers may use together (~2k tokens). */
    const val DEFAULT_BUDGET_CHARS = 7_000

    private const val MAX_TOOL_DESCRIPTION = 160
    private const val MAX_PARAM_DESCRIPTION = 60
    private const val MAX_PROPERTIES = 12
    private const val MAX_ENUM_VALUES = 8
    private const val MAX_DEPTH = 3

    /** First sentence (or first [max] characters) of [text], on one line. */
    fun shortText(text: String, max: Int): String {
        val oneLine = text.replace(Regex("\\s+"), " ").trim()
        if (oneLine.length <= max) return oneLine
        val firstSentence = Regex("^(.{8,$max}?[.!?])(\\s|$)").find(oneLine)?.groupValues?.get(1)
        return firstSentence ?: (oneLine.take(max - 1).trimEnd() + "…")
    }

    fun compactDescription(text: String): String = shortText(text, MAX_TOOL_DESCRIPTION)

    /**
     * Keeps only what the model needs to call the tool: types, enums, required names and a
     * one-line hint per parameter. Required parameters are always kept; optional ones are
     * capped at [MAX_PROPERTIES] in total.
     */
    fun compactSchema(schema: JsonObject, depth: Int = 0): JsonObject {
        val out = JsonObject()
        schema.get("type")?.let { out.add("type", it) }
        schema.get("enum")?.takeIf { it.isJsonArray }?.asJsonArray?.let { values ->
            val capped = JsonArray()
            values.take(MAX_ENUM_VALUES).forEach { capped.add(it) }
            out.add("enum", capped)
        }
        if (depth < MAX_DEPTH) {
            schema.get("items")?.takeIf { it.isJsonObject }?.let { out.add("items", compactSchema(it.asJsonObject, depth + 1)) }
            val props = schema.get("properties")?.takeIf { it.isJsonObject }?.asJsonObject
            if (props != null) {
                val required = schema.get("required")?.takeIf { it.isJsonArray }?.asJsonArray
                    ?.mapNotNull { runCatching { it.asString }.getOrNull() }.orEmpty()
                val names = props.keySet().toList()
                val keep = (names.filter { it in required } + names.filter { it !in required }).take(MAX_PROPERTIES)
                val slim = JsonObject()
                for (name in keep) {
                    val prop = props.get(name)?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                    val compact = compactSchema(prop, depth + 1)
                    prop.get("description")?.takeIf { it.isJsonPrimitive }?.let {
                        compact.addProperty("description", shortText(it.asString, MAX_PARAM_DESCRIPTION))
                    }
                    slim.add(name, compact)
                }
                out.add("properties", slim)
                val keptRequired = JsonArray()
                required.filter { it in keep }.forEach { keptRequired.add(it) }
                if (keptRequired.size() > 0) out.add("required", keptRequired)
            }
        }
        if (out.size() == 0 && depth == 0) out.addProperty("type", "object")
        return out
    }

    /** What the model actually sees for one tool, as a single JSON string. */
    fun describe(ref: McpToolRef, schemaJson: JsonObject): JsonObject = JsonObject().apply {
        addProperty("name", ref.qualifiedName)
        addProperty("description", "[From MCP server \"${ref.serverName}\"] ${compactDescription(ref.description)}")
        add("parameters", compactSchema(schemaJson))
    }

    /** Result of fitting tools into a budget. */
    data class Selection(val chosen: List<McpToolRef>, val skipped: List<McpToolRef>)

    /**
     * Picks as many tools as fit in [budgetChars], taking them round-robin across servers (each
     * server keeps its own tool order) so one huge server can't crowd out the others.
     * [sizeOf] returns the compacted size of a tool.
     */
    fun select(refs: List<McpToolRef>, budgetChars: Int, sizeOf: (McpToolRef) -> Int): Selection {
        val queues = refs.groupBy { it.serverName }.values.map { ArrayDeque(it) }
        val chosen = mutableListOf<McpToolRef>()
        val skipped = mutableListOf<McpToolRef>()
        var used = 0
        var progressed = true
        while (progressed) {
            progressed = false
            for (queue in queues) {
                val next = queue.removeFirstOrNull() ?: continue
                progressed = true
                val size = sizeOf(next)
                if (used + size <= budgetChars) {
                    chosen += next
                    used += size
                } else {
                    skipped += next
                }
            }
        }
        // Keep the model-facing order stable: by server, then the server's own order.
        val order = refs.withIndex().associate { it.value.qualifiedName to it.index }
        return Selection(chosen.sortedBy { order[it.qualifiedName] }, skipped)
    }
}
