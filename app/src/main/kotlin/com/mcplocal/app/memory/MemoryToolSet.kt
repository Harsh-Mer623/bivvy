package com.mcplocal.app.memory

import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import com.mcplocal.app.data.MemoryRepository

/**
 * Exposes the long-term memory store to the model as callable tools. The
 * schema (name/description/params) comes from these annotations, but
 * execution is manual — see `ChatViewModel.executeBuiltinTool` — because
 * `automaticToolCalling` is disabled for the approval gate to work.
 */
class MemoryToolSet(private val repository: MemoryRepository) : ToolSet {

    @Tool(
        description = "[Built-in device tool, not an MCP server] Remember a stable fact or preference " +
            "about the user long-term. Use for names, job, family, likes/dislikes, goals. Do not use " +
            "for temporary chat content.",
    )
    fun saveMemory(
        @ToolParam(description = "The fact to remember, as one self-contained sentence") content: String,
        @ToolParam(
            description = "Category: one of fact, preference, learning. Default: fact",
        ) category: String = "fact",
    ): Map<String, Any> {
        val saved = repository.add(content, category)
        return if (saved) {
            mapOf("status" to "saved", "content" to content.trim())
        } else {
            mapOf("status" to "already_known")
        }
    }

    @Tool(
        description = "[Built-in device tool, not an MCP server] Search long-term memory for what you " +
            "know about the user. Call before answering questions that may depend on prior knowledge of the user.",
    )
    fun searchMemories(
        @ToolParam(description = "Keywords to search for, e.g. 'job' or 'coffee'") query: String,
    ): List<String> = repository.search(query)

    @Tool(
        description = "[Built-in device tool, not an MCP server] Delete one memory when the user asks " +
            "you to forget something. Match the memory text closely.",
    )
    fun deleteMemory(
        @ToolParam(description = "The memory text to forget") content: String,
    ): Map<String, Any> {
        val removed = repository.delete(content)
        return mapOf("status" to if (removed > 0) "deleted" else "not_found")
    }
}
