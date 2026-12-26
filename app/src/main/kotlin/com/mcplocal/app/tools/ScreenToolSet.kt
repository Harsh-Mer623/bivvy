package com.mcplocal.app.tools

import com.google.ai.edge.litertlm.Tool
import com.google.ai.edge.litertlm.ToolParam
import com.google.ai.edge.litertlm.ToolSet
import com.mcplocal.app.screens.Screen
import com.mcplocal.app.screens.ScreenSpecParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Exposes screen rendering to the model as a tool. The tool call itself
 * only validates the spec and publishes it to [lastRenderedScreen] — the
 * actual Compose rendering happens in `ChatViewModel`/`ChatScreen`, which
 * observe this after a successful call and then [consumeScreen] it so it's
 * shown exactly once.
 */
class ScreenToolSet : ToolSet {

    private val _lastRenderedScreen = MutableStateFlow<Screen?>(null)
    val lastRenderedScreen: StateFlow<Screen?> = _lastRenderedScreen.asStateFlow()

    @Tool(
        description = "[Built-in device tool, not an MCP server] Render an interactive screen (cards, " +
            "stats, lists, or a multiple-choice prompt) instead of a plain text reply. Use for " +
            "dashboards, quizzes, or structured summaries.",
    )
    fun renderScreen(
        @ToolParam(
            description = "JSON: {\"title\":string,\"components\":[{\"type\":\"card|stat|list|choice\", ...}]}",
        ) spec: String,
    ): Map<String, Any> {
        val screen = ScreenSpecParser.parse(spec)
            ?: return mapOf("status" to "invalid", "reason" to "Could not parse spec as a valid screen JSON")
        _lastRenderedScreen.value = screen
        return mapOf("status" to "rendered")
    }

    /** Clears the pending screen after `ChatViewModel` has appended it as a message. */
    fun consumeScreen() {
        _lastRenderedScreen.value = null
    }
}
