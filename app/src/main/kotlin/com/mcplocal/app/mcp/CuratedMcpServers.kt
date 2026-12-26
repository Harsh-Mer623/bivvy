package com.mcplocal.app.mcp

/**
 * Starter connections offered for one-tap add. Every entry was checked against the live endpoint
 * (an MCP `initialize` over Streamable HTTP answered, no sign-in needed) on 2026-12-22.
 *
 * [recommended] puts it first, with a badge: the one we suggest to someone who has never used a
 * connection. [tryAsking] is an example request so the value is obvious before adding it.
 * [operator] says honestly who runs it — requests are sent to that service.
 */
data class CuratedMcpServer(
    val name: String,
    val url: String,
    val description: String,
    val tryAsking: String = "",
    val operator: String = "",
    val recommended: Boolean = false,
)

val CURATED_MCP_SERVERS = listOf(
    CuratedMcpServer(
        name = "Weather",
        // Open-Meteo's own host (mcp.open-meteo.com) does not exist; this community server wraps the free Open-Meteo API.
        url = "https://open-meteo.caseyjhand.com/mcp",
        description = "Forecasts, air quality and past weather for any place",
        tryAsking = "What's the weather in Paris this weekend?",
        operator = "Community-run (one developer), uses the free Open-Meteo data",
        recommended = true,
    ),
    CuratedMcpServer(
        name = "DeepWiki",
        url = "https://mcp.deepwiki.com/mcp",
        description = "Ask questions about any public GitHub project",
        tryAsking = "How does the Flutter framework handle routing?",
        operator = "Run by Cognition (DeepWiki)",
    ),
    CuratedMcpServer(
        name = "Context7",
        url = "https://mcp.context7.com/mcp",
        description = "Up-to-date docs for coding libraries and frameworks",
        tryAsking = "Show me the current Jetpack Compose navigation docs",
        operator = "Run by Upstash (Context7), free tier is rate-limited",
    ),
)
