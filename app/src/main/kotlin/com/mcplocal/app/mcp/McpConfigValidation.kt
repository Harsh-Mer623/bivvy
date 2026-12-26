package com.mcplocal.app.mcp

import io.modelcontextprotocol.kotlin.sdk.client.StreamableHttpError
import java.net.URI

/*
 * Pure, unit-tested rules behind the "Add a connection" flow: is this address
 * usable, is this name usable, are these headers legal, and what does a raw
 * connection failure mean in plain words. Nothing here touches Android.
 */

// ─── Server address ─────────────────────────────────────────────────────────

sealed interface UrlCheck {
    /** [url] is the cleaned-up address to save (scheme added if missing). [warning] is shown but doesn't block. */
    data class Valid(val url: String, val warning: String? = null) : UrlCheck

    data class Invalid(val reason: String) : UrlCheck
}

private val COMMAND_WORDS = setOf("npx", "uvx", "node", "python", "python3", "docker", "bunx", "deno", "npm", "pip", "pipx")

/**
 * Validates what the user typed as a server address.
 *
 * https is always fine. Plain http is accepted only for servers on the user's
 * own machine/network (localhost, private IPv4 ranges, `.local`) and comes with a
 * warning, because anything else would send tokens in the clear across the internet.
 * A bare `example.com/mcp` gets `https://` added.
 */
fun checkServerUrl(raw: String): UrlCheck {
    val text = raw.trim()
    if (text.isEmpty()) return UrlCheck.Invalid("Enter the server address.")
    if (text.substringBefore(' ').lowercase() in COMMAND_WORDS) {
        return UrlCheck.Invalid("That looks like a command, not a web address. Local servers go in the \"Paste config\" tab.")
    }
    if (text.any { it.isWhitespace() }) return UrlCheck.Invalid("The address can't contain spaces.")

    val withScheme = if ("://" in text) text else "https://$text"
    val uri = runCatching { URI(withScheme) }.getOrNull()
        ?: return UrlCheck.Invalid("That doesn't look like a valid address.")
    val scheme = uri.scheme?.lowercase()
    if (scheme != "http" && scheme != "https") {
        return UrlCheck.Invalid("Only https:// addresses work here.")
    }
    val host = uri.host?.takeIf { it.isNotBlank() }
        ?: return UrlCheck.Invalid("That doesn't look like a valid address.")
    if (uri.userInfo != null) {
        return UrlCheck.Invalid("Remove the username and password from the address. Put a token in the access token field instead.")
    }

    if (scheme == "https") return UrlCheck.Valid(withScheme)

    return if (isPrivateHost(host)) {
        val local = host.equals("localhost", ignoreCase = true) || host.startsWith("127.") || host == "[::1]"
        UrlCheck.Valid(
            withScheme,
            warning = if (local) {
                "\"localhost\" means this phone itself, not your computer. This address isn't encrypted."
            } else {
                "This address isn't encrypted. Only use it on a network you trust."
            },
        )
    } else {
        UrlCheck.Invalid("Use https://. Plain http:// is only allowed for servers on your own network (like 192.168.x.x).")
    }
}

/** localhost, loopback, RFC1918 ranges, link-local and `.local` names — i.e. "my own network". */
internal fun isPrivateHost(host: String): Boolean {
    val h = host.lowercase()
    if (h == "localhost" || h == "[::1]" || h.endsWith(".local") || h.endsWith(".localhost")) return true
    val parts = h.split('.')
    if (parts.size != 4) return false
    val octets = parts.map { it.toIntOrNull() ?: return false }
    if (octets.any { it !in 0..255 }) return false
    val (a, b) = octets
    return a == 127 || a == 10 || (a == 172 && b in 16..31) || (a == 192 && b == 168) || (a == 169 && b == 254)
}

/** Key for "is this the same server I already have": scheme/host case and a trailing slash don't matter. */
fun urlIdentity(url: String): String {
    val t = url.trim()
    val uri = runCatching { URI(t) }.getOrNull() ?: return t.trimEnd('/').lowercase()
    val host = uri.host?.lowercase() ?: return t.trimEnd('/').lowercase()
    val port = if (uri.port == -1) "" else ":${uri.port}"
    val path = (uri.rawPath ?: "").trimEnd('/')
    val query = uri.rawQuery?.let { "?$it" } ?: ""
    return "${uri.scheme?.lowercase()}://$host$port$path$query"
}

/** A readable default name from an address: `https://mcp.deepwiki.com/mcp` → `Deepwiki`. */
fun suggestNameFromUrl(url: String): String {
    val host = runCatching { URI(if ("://" in url) url.trim() else "https://${url.trim()}").host }.getOrNull()
        ?.removePrefix("www.")
        ?.takeIf { it.isNotBlank() }
        ?: return ""
    if (host.all { it.isDigit() || it == '.' } || host.startsWith("[")) return host
    val labels = host.split('.').filter { it.isNotEmpty() }
    val core = if (labels.size >= 2) labels[labels.size - 2] else labels.firstOrNull().orEmpty()
    return core.replaceFirstChar { it.uppercase() }.take(MAX_NAME_LENGTH)
}

// ─── Name ───────────────────────────────────────────────────────────────────

const val MAX_NAME_LENGTH = 40

/** Null when [raw] is a usable, unused connection name; otherwise the problem in plain words. */
fun checkConnectionName(raw: String, existing: Collection<String>): String? {
    val name = raw.trim()
    return when {
        name.isEmpty() -> "Give this connection a name."
        name.length > MAX_NAME_LENGTH -> "Keep the name under $MAX_NAME_LENGTH characters."
        // McpManager namespaces tools as server__tool; a "__" in the name would split in the wrong place.
        "__" in name -> "The name can't contain a double underscore (__)."
        existing.any { it.equals(name, ignoreCase = true) } -> "You already have a connection named \"$name\"."
        else -> null
    }
}

/** Makes an arbitrary name from a pasted config safe to store: no `__`, trimmed, length-capped. Null if nothing is left. */
fun sanitizeConnectionName(raw: String): String? =
    raw.trim().replace(Regex("_{2,}"), "_").take(MAX_NAME_LENGTH).trim().ifEmpty { null }

// ─── Headers ────────────────────────────────────────────────────────────────

private val HEADER_NAME = Regex("^[A-Za-z0-9!#$%&'*+.^_`|~-]+$")

/** Headers the transport sets itself; letting the user override them would break the protocol. */
private val RESERVED_HEADERS = setOf(
    "host", "content-length", "content-type", "accept", "transfer-encoding", "connection",
    "mcp-session-id", "mcp-protocol-version", "last-event-id",
)

/** Null when the header is fine, otherwise why not. */
fun checkHeader(name: String, value: String): String? {
    val n = name.trim()
    return when {
        n.isEmpty() -> "A header needs a name."
        !HEADER_NAME.matches(n) -> "\"$n\" isn't a valid header name (letters, digits and - only, no spaces)."
        n.lowercase() in RESERVED_HEADERS -> "\"$n\" is set automatically and can't be changed."
        value.any { it == '\r' || it == '\n' || (it.code < 32 && it != '\t') } -> "The value for \"$n\" has a line break or hidden character."
        else -> null
    }
}

sealed interface HeadersResult {
    data class Ok(val headers: Map<String, String>) : HeadersResult
    data class Error(val message: String) : HeadersResult
}

/**
 * Combines the friendly "access token" field and the advanced custom header rows into the header map
 * stored with the server. A bare token becomes `Authorization: Bearer <token>`; one that already starts
 * with `Bearer ` or `Basic ` is kept as is. Rows with both fields blank are ignored.
 */
fun buildHeaders(token: String, rows: List<Pair<String, String>>): HeadersResult {
    val out = linkedMapOf<String, String>()
    val t = token.trim()
    if (t.isNotEmpty()) {
        val lower = t.lowercase()
        val value = if (lower.startsWith("bearer ") || lower.startsWith("basic ")) t else "Bearer $t"
        checkHeader("Authorization", value)?.let { return HeadersResult.Error(it) }
        out["Authorization"] = value
    }
    for ((rawName, rawValue) in rows) {
        val name = rawName.trim()
        val value = rawValue.trim()
        if (name.isEmpty() && value.isEmpty()) continue
        if (name.isEmpty()) return HeadersResult.Error("A header value needs a name too.")
        if (value.isEmpty()) return HeadersResult.Error("The header \"$name\" has no value. Fill it in or remove it.")
        checkHeader(name, value)?.let { return HeadersResult.Error(it) }
        if (out.keys.any { it.equals(name, ignoreCase = true) }) {
            return HeadersResult.Error(
                if (name.equals("Authorization", ignoreCase = true) && t.isNotEmpty()) {
                    "You filled in the access token and an Authorization header. Use just one."
                } else {
                    "The header \"$name\" appears twice."
                },
            )
        }
        out[name] = value
    }
    return HeadersResult.Ok(out)
}

// ─── Failure → plain words ──────────────────────────────────────────────────

enum class ProblemKind {
    Cleartext, UnknownHost, Offline, Refused, Timeout, Tls, NeedsAuth, Forbidden, NotFound,
    NotMcp, RateLimited, ServerError, Sandbox, Dropped, Unknown,
}

/** A connection failure a person can act on: what happened ([title]), what to do ([hint]), raw text ([detail]). */
data class ConnectionProblem(val kind: ProblemKind, val title: String, val hint: String, val detail: String?)

/** Classifies a thrown connection error, using HTTP status and the cause chain as well as the text. */
fun describeConnectionError(error: Throwable): ConnectionProblem {
    val chain = generateSequence(error) { it.cause }.take(8).toList()
    val text = buildString {
        chain.forEach { t ->
            append(t.javaClass.name).append(": ").append(t.message.orEmpty()).append('\n')
            if (t is StreamableHttpError) t.code?.let { append("HTTP ").append(it).append('\n') }
        }
    }
    val detail = chain.firstNotNullOfOrNull { it.message?.takeIf(String::isNotBlank) }
    return classify(text, detail)
}

/** Same, from the message string the connection manager keeps in its state. */
fun describeConnectionError(message: String?): ConnectionProblem = classify(message.orEmpty(), message)

private fun classify(text: String, rawDetail: String?): ConnectionProblem {
    val s = text.lowercase()
    val detail = rawDetail?.trim()?.takeIf { it.isNotEmpty() }?.take(DETAIL_MAX)
    fun problem(kind: ProblemKind, title: String, hint: String) = ConnectionProblem(kind, title, hint, detail)
    fun has(vararg needles: String) = needles.any { it in s }
    fun status(vararg codes: Int) = codes.any { Regex("(?<![0-9])$it(?![0-9])").containsMatchIn(s) }

    return when {
        has("cleartext") -> problem(
            ProblemKind.Cleartext, "Blocked: not encrypted",
            "Android doesn't allow plain http:// connections in this app. Use an https:// address.",
        )
        has("sandbox not ready") -> problem(
            ProblemKind.Sandbox, "Local server couldn't start",
            "The on-device Linux sandbox isn't ready. It needs an internet connection the first time (about 100 MB). Try again on Wi-Fi.",
        )
        has("unable to resolve host", "unknownhost", "no address associated", "nodename nor servname", "name or service not known") ->
            problem(ProblemKind.UnknownHost, "Can't find that server", "Check the address for typos, and that you're online.")
        has("network is unreachable", "no route to host", "software caused connection abort") ->
            problem(ProblemKind.Offline, "No internet connection", "Connect to Wi-Fi or mobile data, then try again.")
        has("sslhandshake", "sslpeerunverified", "certificate", "trust anchor", "cert path", "ssl error", "sslexception") ->
            problem(
                ProblemKind.Tls, "Secure connection failed",
                "The server's certificate isn't trusted, or your phone's date and time are wrong.",
            )
        status(401) || has("unauthorized", "invalid_token", "authentication required") -> problem(
            ProblemKind.NeedsAuth, "Needs sign-in",
            "This server wants an access token. Add it in the access token field. Signing in through a browser (OAuth) isn't supported yet.",
        )
        status(403) || has("forbidden") -> problem(
            ProblemKind.Forbidden, "Access denied",
            "The server rejected your token or it lacks permission. Check the token and try again.",
        )
        status(429) || has("too many requests", "rate limit") ->
            problem(ProblemKind.RateLimited, "Too many requests", "The server is limiting you. Wait a minute and try again.")
        status(404) || has("not found") -> problem(
            ProblemKind.NotFound, "No MCP server at this address",
            "The server answered, but there's nothing here. Check the path (it usually ends in /mcp).",
        )
        has("connection refused", "econnrefused", "failed to connect") -> problem(
            ProblemKind.Refused, "The server refused the connection",
            "Nothing is accepting connections at that address and port. Check the address, or the server may be down.",
        )
        has("timed out", "timeout") -> problem(
            ProblemKind.Timeout, "The server took too long to answer",
            "It may be busy or asleep. Try again in a moment, or check your connection.",
        )
        status(500, 502, 503, 504) || has("internal server error", "bad gateway", "service unavailable") -> problem(
            ProblemKind.ServerError, "The server had a problem",
            "This is on the server's side, not your phone. Try again later.",
        )
        status(405, 406, 415) || has("expected start of the object", "unexpected json", "serializationexception", "content-type", "text/html", "<html", "unexpected character") ->
            problem(
                ProblemKind.NotMcp, "That doesn't look like an MCP server",
                "It answered, but not in the MCP format. Make sure it's a Streamable HTTP MCP address (older /sse addresses aren't supported).",
            )
        has("gave up after", "connection closed", "connection reset", "broken pipe", "unexpected end of stream", "eof") -> problem(
            ProblemKind.Dropped, "Connection lost",
            "The connection dropped. Check your internet, then tap Reconnect.",
        )
        else -> problem(ProblemKind.Unknown, "Couldn't connect", "Try again. If it keeps failing, check the address and token.")
    }
}

private const val DETAIL_MAX = 200
