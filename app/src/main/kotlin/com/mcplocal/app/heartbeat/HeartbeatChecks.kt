package com.mcplocal.app.heartbeat

import com.mcplocal.app.data.Memory
import com.mcplocal.app.data.MemoryRepository
import com.mcplocal.app.mcp.McpServerState

/**
 * Flags memories worth a human look: near-duplicates (likely the model
 * saved the same fact twice with slightly different wording) and memories
 * one recall away from permanent promotion into the system prompt, which
 * the user might want to confirm is actually something worth remembering
 * forever. Pure and Worker-free so it's trivially unit-testable.
 */
fun reviewMemories(memories: List<Memory>): String? {
    val almostPromoted = memories.filter { it.hitCount == MemoryRepository.PROMOTION_HITS - 1 }
    val duplicates = memories
        .groupBy { it.content.trim().lowercase() }
        .filterValues { it.size > 1 }
        .values
        .map { it.first() }

    if (almostPromoted.isEmpty() && duplicates.isEmpty()) return null

    return buildString {
        if (almostPromoted.isNotEmpty()) {
            append("About to become a core memory: ")
            append(almostPromoted.joinToString { "\"${it.content}\"" })
        }
        if (duplicates.isNotEmpty()) {
            if (isNotEmpty()) append(". ")
            append("Possible duplicate memories: ")
            append(duplicates.joinToString { "\"${it.content}\"" })
        }
    }
}

/** Flags any enabled MCP server whose latest connection attempt failed. */
fun checkServerHealth(states: List<McpServerState>): String? {
    val unhealthy = states.filter { it.server.enabled && it.error != null }
    if (unhealthy.isEmpty()) return null
    return "MCP server(s) not connected: " + unhealthy.joinToString { "${it.server.name} (${it.error})" }
}
