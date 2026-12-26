package com.mcplocal.app.mcp

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

/** One server found in a pasted config, plus anything the user should know before adding it. */
data class ParsedServer(val server: McpServer, val notes: List<String> = emptyList())

/** An entry that was in the paste but can't be used, and why — shown instead of silently dropping it. */
data class ConfigProblem(val name: String?, val reason: String)

/**
 * Result of reading a pasted config. [error] is set only when nothing could be read at all
 * (not JSON, or no servers inside); otherwise [servers] and [problems] can both be non-empty.
 */
data class McpConfigParseResult(
    val servers: List<ParsedServer> = emptyList(),
    val problems: List<ConfigProblem> = emptyList(),
    val error: String? = null,
)

/**
 * Parses the `mcpServers` JSON config shape other MCP clients already use (Claude Desktop, Cursor,
 * VS Code `servers`, ...) so a user can paste a server definition instead of typing each field.
 *
 * Remote (Streamable HTTP): `url` (also `serverUrl` / `httpUrl`) + optional `headers`.
 * Local (stdio, run in the on-device Linux sandbox): `command` + `args` + `env`.
 *
 * Also accepted: a bare `{ "name": { ... } }` map, one unwrapped server object, a single bare URL,
 * a ```json fenced block, smart quotes from a chat app, comments and trailing commas, `"disabled": true`,
 * and the very common `npx mcp-remote https://…` wrapper (turned into a plain remote connection).
 * Never throws.
 */
fun parseMcpServerConfigDetailed(rawInput: String): McpConfigParseResult {
    val text = cleanPastedConfig(rawInput)
    if (text.isEmpty()) return McpConfigParseResult(error = "Paste a config to import.")

    // A lone address pasted into the config box: treat it as a one-server config.
    if (text.startsWith("http://", ignoreCase = true) || text.startsWith("https://", ignoreCase = true)) {
        if (text.none { it.isWhitespace() }) return parseServers(listOf(null to JsonObject(mapOf("url" to JsonPrimitive(text)))))
    }

    val root = try {
        LENIENT.parseToJsonElement(text) as? JsonObject
    } catch (_: Exception) {
        return McpConfigParseResult(error = "That isn't valid JSON. Copy the whole block, starting at { and ending at }.")
    } ?: return McpConfigParseResult(error = "That isn't a config object. It should start with { and look like {\"mcpServers\": {…}}.")

    if (listOf("url", "serverUrl", "httpUrl", "command").any { it in root }) {
        return parseServers(listOf(null to root))
    }
    val container = (root["mcpServers"] as? JsonObject)
        ?: (root["servers"] as? JsonObject)
        ?: ((root["mcp"] as? JsonObject)?.get("servers") as? JsonObject)
        ?: root
    val entries = container.entries.map { (name, value) -> name to value }
    if (entries.isEmpty()) return McpConfigParseResult(error = "No servers found in that config.")
    return parseServers(entries)
}

/** Back-compat: just the usable servers. */
fun parseMcpServerConfig(rawJson: String): List<McpServer> = parseMcpServerConfigDetailed(rawJson).servers.map { it.server }

@OptIn(ExperimentalSerializationApi::class)
private val LENIENT = Json {
    isLenient = true
    allowComments = true
    allowTrailingComma = true
}

private fun cleanPastedConfig(raw: String): String {
    var t = raw.trim().removePrefix("\uFEFF")
        .replace('\u201C', '"').replace('\u201D', '"')
        .replace('\u2018', '\'').replace('\u2019', '\'')
    if (t.startsWith("```")) {
        t = t.removePrefix("```").substringAfter('\n', "").removeSuffix("```")
    }
    return t.trim()
}

private fun parseServers(entries: List<Pair<String?, JsonElement>>): McpConfigParseResult {
    val servers = mutableListOf<ParsedServer>()
    val problems = mutableListOf<ConfigProblem>()
    for ((name, value) in entries) {
        val obj = value as? JsonObject
        if (obj == null) {
            // Unrelated top-level keys in a bare map (e.g. "version": 1) aren't servers; mention only object-less names.
            problems += ConfigProblem(name, "isn't a server definition.")
            continue
        }
        when (val result = parseOne(name, obj)) {
            is OneResult.Ok -> servers += result.parsed
            is OneResult.Bad -> problems += ConfigProblem(name, result.reason)
        }
    }
    return if (servers.isEmpty()) {
        McpConfigParseResult(
            problems = problems,
            error = "None of those entries could be used.",
        )
    } else {
        McpConfigParseResult(servers = servers, problems = problems)
    }
}

private sealed interface OneResult {
    data class Ok(val parsed: ParsedServer) : OneResult
    data class Bad(val reason: String) : OneResult
}

private fun parseOne(name: String?, obj: JsonObject): OneResult {
    val enabled = obj["disabled"].asBoolean() != true
    val type = obj["type"].asString()?.lowercase()
    val command = obj["command"].asString()?.takeIf { it.isNotBlank() }
    val url = (obj["url"].asString() ?: obj["serverUrl"].asString() ?: obj["httpUrl"].asString())?.takeIf { it.isNotBlank() }

    if (command != null) {
        val args = (obj["args"] as? JsonArray)?.mapNotNull { it.asString() } ?: emptyList()
        remoteFromMcpRemote(command, args)?.let { (remoteUrl, headerLines, transportNote) ->
            return remoteServer(name, remoteUrl, headerLines, enabled, extraNotes = listOfNotNull("Converted from an mcp-remote command.", transportNote))
        }
        val resolved = sanitizeConnectionName(name.orEmpty()) ?: sanitizeConnectionName(command.substringAfterLast('/'))
            ?: return OneResult.Bad("has no usable name.")
        val env = stringMap(obj["env"])
        return OneResult.Ok(ParsedServer(McpServer(name = resolved, enabled = enabled, command = command, args = args, env = env)))
    }

    if (url == null) {
        return OneResult.Bad("has neither a url (remote server) nor a command (local server).")
    }
    val notes = mutableListOf<String>()
    if (type == "sse" || url.trimEnd('/').endsWith("/sse", ignoreCase = true)) {
        notes += "This looks like an older SSE address. This app speaks Streamable HTTP, so it may not connect."
    }
    return remoteServer(name, url, stringMap(obj["headers"]).map { (k, v) -> "$k: $v" }, enabled, notes)
}

private fun remoteServer(
    name: String?,
    url: String,
    headerLines: List<String>,
    enabled: Boolean,
    extraNotes: List<String> = emptyList(),
): OneResult {
    val notes = extraNotes.toMutableList()
    val check = checkServerUrl(url)
    val cleanUrl = when (check) {
        is UrlCheck.Invalid -> return OneResult.Bad(check.reason)
        is UrlCheck.Valid -> check.url.also { v -> check.warning?.let { notes += it } }
    }
    val headers = linkedMapOf<String, String>()
    for (line in headerLines) {
        val key = line.substringBefore(':').trim()
        val value = line.substringAfter(':', "").trim()
        if (value.contains("\${")) return OneResult.Bad("uses a placeholder like \${VAR} in a header. Replace it with the real value first.")
        checkHeader(key, value)?.let { return OneResult.Bad(it) }
        headers[key] = value
    }
    val resolved = sanitizeConnectionName(name.orEmpty()) ?: sanitizeConnectionName(suggestNameFromUrl(cleanUrl))
        ?: return OneResult.Bad("has no usable name.")
    return OneResult.Ok(ParsedServer(McpServer(name = resolved, enabled = enabled, url = cleanUrl, headers = headers), notes))
}

private data class McpRemote(val url: String, val headerLines: List<String>, val transportNote: String?)

/** `npx -y mcp-remote https://host/mcp --header "Authorization: Bearer x"` → the URL and headers inside it. */
private fun remoteFromMcpRemote(command: String, args: List<String>): McpRemote? {
    val runner = command.substringAfterLast('/').lowercase()
    if (runner !in setOf("npx", "npx.cmd", "bunx", "pnpm", "yarn")) return null
    val start = args.indexOfFirst { it.substringBefore('@').equals("mcp-remote", ignoreCase = true) }
    if (start < 0) return null
    val rest = args.drop(start + 1)
    val url = rest.firstOrNull { it.startsWith("http://", true) || it.startsWith("https://", true) } ?: return null
    val headerLines = rest.windowed(2).filter { it[0] == "--header" }.map { it[1] }
    val sse = rest.windowed(2).any { it[0] == "--transport" && it[1].startsWith("sse") }
    return McpRemote(url, headerLines, if (sse) "Set to the older SSE transport; this app speaks Streamable HTTP, so it may not connect." else null)
}

private fun JsonElement?.asString(): String? = (this as? JsonPrimitive)?.contentOrNull

private fun JsonElement?.asBoolean(): Boolean? = (this as? JsonPrimitive)?.booleanOrNull

private fun stringMap(element: JsonElement?): Map<String, String> =
    (element as? JsonObject)
        ?.entries
        ?.mapNotNull { (key, value) -> value.asString()?.let { key to it } }
        ?.toMap()
        ?: emptyMap()
