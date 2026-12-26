package com.mcplocal.app.mcp

import android.util.Log
import com.mcplocal.app.sandbox.LinuxSandbox
import com.mcplocal.app.sandbox.SandboxProgress
import com.mcplocal.app.util.HostPolicy
import io.ktor.client.HttpClient
import io.ktor.client.plugins.sse.SSE
import io.modelcontextprotocol.kotlin.sdk.client.Client
import io.modelcontextprotocol.kotlin.sdk.client.ClientOptions
import io.modelcontextprotocol.kotlin.sdk.client.StdioClientTransport
import io.modelcontextprotocol.kotlin.sdk.client.StreamableHttpClientTransport
import io.modelcontextprotocol.kotlin.sdk.shared.RequestOptions
import io.modelcontextprotocol.kotlin.sdk.types.ClientCapabilities
import io.modelcontextprotocol.kotlin.sdk.types.CreateMessageRequest
import io.modelcontextprotocol.kotlin.sdk.types.CreateMessageResult
import io.modelcontextprotocol.kotlin.sdk.types.ElicitRequest
import io.modelcontextprotocol.kotlin.sdk.types.ElicitResult
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.Method
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.modelcontextprotocol.kotlin.sdk.types.Tool
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.io.asSink
import kotlinx.io.asSource
import kotlinx.io.buffered
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/**
 * Connection state of one configured server.
 *
 * [reconnecting] is true while automatic reconnection is in progress after
 * the connection dropped; [tools] is kept during that time so the model's
 * tool list (and with it the live conversation) is not reset by a short
 * network blip. [reconnectAttempt] is the 1-based attempt in progress.
 */
data class McpServerState(
    val server: McpServer,
    val connected: Boolean = false,
    val tools: List<Tool> = emptyList(),
    val error: String? = null,
    val reconnecting: Boolean = false,
    val reconnectAttempt: Int = 0,
)

/**
 * Answers the requests an MCP server can send *to* this client: sampling
 * (borrow the on-device model) and elicitation (ask the user a question).
 * Implemented by the app layer, which owns the model and the UI.
 */
interface McpServerRequestHandler {
    suspend fun createMessage(serverName: String, request: CreateMessageRequest): CreateMessageResult
    suspend fun elicit(serverName: String, request: ElicitRequest): ElicitResult
}

/**
 * Manages MCP server connections — Streamable HTTP for remote servers, and
 * a stdio process run inside [LinuxSandbox] for local ones. One [Client]
 * per server either way; tools are namespaced `servername__toolname` so
 * multiple servers never collide. The rest of the app (approval gate, tool
 * dispatch, [availableTools]) doesn't know or care which transport a given
 * server uses — that's decided once, here, in [connect].
 *
 * **Locking.** Each server has its own [connectLocks] entry for connect and
 * disconnect, and its own [perServerCallLocks] entry for the `callTool`
 * round-trip; [sessions] is a concurrent map read without any lock. No
 * lock is shared between servers, so a slow or hanging connect (or an
 * automatic reconnect attempt) to one server never blocks tool calls to
 * any other — a real bug this project hit when one global lock covered
 * both connect and call.
 *
 * **Reconnection (Phase 2, F5).** A stdio server whose process exits is
 * noticed through the client's `onClose`; an HTTP server is noticed when a
 * call fails with a connection-level error (see
 * [McpReconnectPolicy.isConnectionFailure]). Either way the server goes to
 * `reconnecting` and is retried with growing delays; after
 * [McpReconnectPolicy.MAX_ATTEMPTS] it is marked failed until the user
 * taps Reconnect. A tool call to a server that is down first tries one
 * immediate reconnect before failing.
 *
 * **Server-to-client requests (Phase 2, F1/F2).** When [requestHandler] is
 * set, every client advertises the sampling and (form-mode) elicitation
 * capabilities and routes those requests to it.
 */
class McpManager(
    private val sandbox: LinuxSandbox,
    private val requestHandler: McpServerRequestHandler? = null,
) {

    private val httpClient = HttpClient { install(SSE) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val sessions = ConcurrentHashMap<String, Client>()

    /** Stdio servers only — the spawned sandbox process, killed on disconnect so it never outlives the app. */
    private val stdioProcesses = ConcurrentHashMap<String, Process>()

    /** Configs of servers the app wants connected; only these are ever reconnected automatically. */
    private val wantedServers = ConcurrentHashMap<String, McpServer>()

    private val connectLocks = ConcurrentHashMap<String, Mutex>()
    private val perServerCallLocks = ConcurrentHashMap<String, Mutex>()
    private val reconnectJobs = ConcurrentHashMap<String, Job>()

    private val _states = MutableStateFlow<List<McpServerState>>(emptyList())

    /** Live connection states, one per configured server. */
    val states: StateFlow<List<McpServerState>> = _states.asStateFlow()

    /**
     * Connects (or reconnects) to [server] and caches its tool list. Cancels
     * any automatic reconnection in progress for it: an explicit connect —
     * app start, the user's Reconnect button — always wins.
     */
    suspend fun connect(server: McpServer): Result<Int> {
        wantedServers[server.name] = server
        reconnectJobs.remove(server.name)?.cancel()
        updateState(McpServerState(server, error = null))
        return connectOnce(server, reconnectAttempt = null)
    }

    /**
     * One connection attempt. With [reconnectAttempt] set (automatic
     * reconnection) a failure keeps the server in the `reconnecting` state
     * with its previous tools; without it a failure is a plain error.
     */
    private suspend fun connectOnce(server: McpServer, reconnectAttempt: Int?): Result<Int> =
        lockFor(server.name).withLock {
            closeSession(server.name)
            val mcpClient = newClient(server.name)
            try {
                if (server.isStdio) connectStdio(server, mcpClient) else connectHttp(server, mcpClient)
                val tools = mcpClient.listTools().tools
                sessions[server.name] = mcpClient
                updateState(McpServerState(server, connected = true, tools = tools))
                Result.success(tools.size)
            } catch (e: CancellationException) {
                runCatching { mcpClient.close() }
                stdioProcesses.remove(server.name)?.destroyForcibly()
                throw e
            } catch (t: Throwable) {
                Log.w(TAG, "Connect to '${server.name}' failed", t)
                runCatching { mcpClient.close() }
                stdioProcesses.remove(server.name)?.destroyForcibly()
                val message = t.message ?: t.javaClass.simpleName
                if (reconnectAttempt != null) {
                    val previousTools = stateOf(server.name)?.tools.orEmpty()
                    updateState(
                        McpServerState(
                            server,
                            tools = previousTools,
                            error = message,
                            reconnecting = true,
                            reconnectAttempt = reconnectAttempt,
                        ),
                    )
                } else {
                    updateState(McpServerState(server, error = message))
                }
                Result.failure(t)
            }
        }

    private fun newClient(serverName: String): Client {
        val handler = requestHandler
        val capabilities = if (handler != null) {
            // An empty Elicitation object means form mode only: this client has no
            // browser flow for URL-mode elicitation.
            ClientCapabilities(sampling = ClientCapabilities.sampling, elicitation = ClientCapabilities.elicitation)
        } else {
            ClientCapabilities()
        }
        val client = object : Client(
            clientInfo = Implementation(name = "Bivvy", version = "1.0"),
            options = ClientOptions(capabilities = capabilities),
        ) {
            override fun onClose() {
                super.onClose()
                onSessionClosed(serverName, this)
            }
        }
        if (handler != null) {
            client.setRequestHandler<CreateMessageRequest>(Method.Defined.SamplingCreateMessage) { request, _ ->
                handler.createMessage(serverName, request)
            }
            // Registered directly instead of through Client.setElicitationHandler, whose
            // handler is a plain (non-suspend) function: waiting for the user's answer
            // there would block a dispatcher thread for as long as the dialog is open.
            client.setRequestHandler<ElicitRequest>(Method.Defined.ElicitationCreate) { request, _ ->
                handler.elicit(serverName, request)
            }
        }
        return client
    }

    private suspend fun connectHttp(server: McpServer, mcpClient: Client) {
        val url = server.url ?: error("Server '${server.name}' has no URL configured")
        withContext(Dispatchers.IO) { checkHttpUrlAllowed(url)?.let { error(it) } }
        val transport = StreamableHttpClientTransport(
            client = httpClient,
            url = url,
            requestBuilder = { server.headers.forEach { (key, value) -> headers.append(key, value) } },
        )
        withTimeoutOrNull(HTTP_CONNECT_TIMEOUT) { mcpClient.connect(transport) }
            ?: error("Timed out after ${HTTP_CONNECT_TIMEOUT.inWholeSeconds}s connecting to ${url.substringBefore('?')}")
    }

    /**
     * Spawns [McpServer.command] inside the sandbox and connects to it over
     * stdio. Bootstraps the sandbox first if this is the first stdio server
     * ever used — that can mean a real download+install wait the first
     * time (see [LinuxSandbox.ensureReady]); [McpServerState.error] carries
     * whatever that step failed on, same as any other connect failure.
     * Deliberately no overall timeout here, for that same first-time wait.
     */
    private suspend fun connectStdio(server: McpServer, mcpClient: Client) {
        val command = server.command ?: error("Server '${server.name}' has no command configured")
        val readiness = sandbox.ensureReady().last()
        if (readiness is SandboxProgress.Failed) {
            error("Sandbox not ready: ${readiness.message}")
        }

        val shellCommand = sandbox.buildCommand(command, server.args)
        val process = sandbox.launcher().start(shellCommand, extraEnv = server.env)
        stdioProcesses[server.name] = process

        // The SDK's own `error` transport param routes stderr through
        // KotlinLogging/slf4j, which has no backend wired up on Android — it
        // gets silently dropped, leaving only an opaque "Connection closed"
        // when the child process dies before the handshake completes.
        // Capturing stderr ourselves and folding it into the thrown message
        // is the only way to see e.g. "npm error 404 Not Found" instead.
        val stderr = StringBuilder()
        val stderrJob = CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                process.errorStream.bufferedReader().forEachLine { line ->
                    synchronized(stderr) {
                        if (stderr.length < MAX_STDERR_CAPTURE) stderr.appendLine(line)
                    }
                }
            }
        }

        val transport = StdioClientTransport(
            input = process.inputStream.asSource().buffered(),
            output = process.outputStream.asSink().buffered(),
        )
        try {
            mcpClient.connect(transport)
        } catch (t: Throwable) {
            stderrJob.cancel()
            val captured = synchronized(stderr) { stderr.toString() }.trim()
            throw IllegalStateException(if (captured.isEmpty()) t.message else "${t.message}: $captured", t)
        }
    }

    suspend fun disconnect(name: String) {
        wantedServers.remove(name)
        reconnectJobs.remove(name)?.cancel()
        lockFor(name).withLock {
            closeSession(name)
            _states.update { states -> states.filterNot { it.server.name == name } }
        }
        // Nothing reads this until a future callTool looks it up, so removing it
        // outside the lock is safe and keeps the map from growing unbounded across
        // add/remove churn. connectLocks entries are kept on purpose: removing one
        // while a connect is waiting on it would let a second, different lock for
        // the same server be created, and two connects could then run at once.
        perServerCallLocks.remove(name)
    }

    fun forget(name: String) {
        wantedServers.remove(name)
        reconnectJobs.remove(name)?.cancel()
        _states.update { states -> states.filterNot { it.server.name == name } }
    }

    /**
     * All tools across usable servers, namespaced for the model. A server
     * that is reconnecting keeps its tools listed — see [McpServerState].
     */
    fun availableTools(): List<McpToolRef> {
        val allStates = _states.value
        val serverWire = McpNaming.wireNames(allStates.map { it.server.name }, collapseUnderscores = true)
        return allStates
            .filter { it.connected || it.reconnecting }
            .flatMap { state ->
                val toolWire = McpNaming.wireNames(state.tools.map { it.name }, collapseUnderscores = false)
                state.tools.map { tool ->
                    McpToolRef(
                        qualifiedName = "${serverWire.getValue(state.server.name)}$DELIMITER${toolWire.getValue(tool.name)}",
                        description = tool.description ?: "",
                        inputSchema = tool.inputSchema,
                        serverName = state.server.name,
                        toolName = tool.name,
                    )
                }
            }
    }

    /**
     * Executes one tool call and returns the concatenated text content.
     *
     * Per the MCP spec, a tool-level failure (bad args, the remote API
     * rejecting the request, etc.) comes back as a normal, successful
     * [CallToolResult] with `isError = true` — it is NOT a transport
     * exception. Missing that flag meant a failed call and a successful one
     * were indistinguishable to the model: the error text just came back as
     * if it were the answer. [Result.failure] here is reserved for this
     * app's own problems (not connected, transport/network failure);
     * [Result.success] always carries the tool's real content, prefixed
     * with `error:` when the server itself reported one.
     *
     * The timeout is [TOOL_CALL_TIMEOUT] rather than the SDK's 60s default:
     * while a tool runs, its server may ask the user a question or borrow
     * the on-device model (F1/F2), and a person reading a dialog plus a
     * phone generating text easily take more than a minute.
     */
    suspend fun callTool(qualifiedName: String, arguments: JsonObject): Result<String> {
        val (serverName, toolName) = resolveQualifiedName(qualifiedName)

        val session = sessions[serverName]
            ?: reconnectNow(serverName)
            ?: return Result.failure(IllegalStateException("Server '$serverName' is not connected"))

        val callLock = perServerCallLocks.computeIfAbsent(serverName) { Mutex() }
        return callLock.withLock {
            try {
                val result = session.callTool(
                    name = toolName,
                    arguments = arguments,
                    options = RequestOptions(timeout = TOOL_CALL_TIMEOUT),
                )
                val text = capToolResult(
                    result.content.filterIsInstance<TextContent>().joinToString("\n") { it.text }
                        .ifEmpty { "(tool returned no text content)" },
                )
                if (result.isError == true) {
                    Log.w(TAG, "MCP tool '$qualifiedName' reported an error (${text.length} chars)")
                    // Small on-device models tend to answer "please tell me which options you want" to
                    // a bad-arguments error instead of fixing the call. Tell them what to do next.
                    Result.success("error: $text\n$ERROR_RETRY_HINT")
                } else {
                    Result.success(text)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Log.w(TAG, "MCP tool '$qualifiedName' failed to execute", t)
                if (McpReconnectPolicy.isConnectionFailure(t)) connectionLost(serverName, session)
                Result.failure(t)
            }
        }
    }

    /**
     * Maps the wire name the model used (`server__tool`, sanitised — see [McpNaming]) back to
     * the configured server name and the server's own tool name. Falls back to the raw
     * split for names that match nothing, so an unknown tool fails with a clear message.
     */
    private fun resolveQualifiedName(qualifiedName: String): Pair<String, String> {
        val serverPart = qualifiedName.substringBefore(DELIMITER)
        val toolPart = qualifiedName.substringAfter(DELIMITER, "")
        val states = _states.value
        val serverWire = McpNaming.wireNames(states.map { it.server.name }, collapseUnderscores = true)
        val state = states.firstOrNull { serverWire[it.server.name] == serverPart }
            ?: return serverPart to toolPart
        val toolWire = McpNaming.wireNames(state.tools.map { it.name }, collapseUnderscores = false)
        val realTool = toolWire.entries.firstOrNull { it.value == toolPart }?.key ?: toolPart
        return state.server.name to realTool
    }

    /** One immediate attempt for a server that is down, before a tool call gives up on it. */
    private suspend fun reconnectNow(serverName: String): Client? {
        val server = wantedServers[serverName] ?: return null
        reconnectJobs.remove(serverName)?.cancel()
        val attempt = (stateOf(serverName)?.reconnectAttempt ?: 0) + 1
        val connected = connectOnce(server, reconnectAttempt = attempt).isSuccess
        if (!connected) scheduleReconnect(serverName)
        return sessions[serverName]
    }

    /** Called from the SDK when a client's transport closes, for whatever reason. */
    private fun onSessionClosed(serverName: String, client: Client) {
        // Only the live session counts. disconnect() and connectOnce() remove a
        // session from the map *before* closing it, so an intended close lands here
        // with sessions[serverName] already gone or replaced, and is ignored.
        if (!sessions.remove(serverName, client)) return
        Log.w(TAG, "Connection to '$serverName' closed unexpectedly")
        stdioProcesses.remove(serverName)?.destroyForcibly()
        scheduleReconnect(serverName)
    }

    private fun connectionLost(serverName: String, client: Client) {
        if (!sessions.remove(serverName, client)) return
        stdioProcesses.remove(serverName)?.destroyForcibly()
        scope.launch { runCatching { client.close() } }
        scheduleReconnect(serverName)
    }

    /** Starts automatic reconnection for [serverName] unless it is already running. */
    private fun scheduleReconnect(serverName: String) {
        val server = wantedServers[serverName] ?: return
        reconnectJobs.compute(serverName) { _, existing ->
            if (existing?.isActive == true) existing else scope.launch { reconnectLoop(server) }
        }
    }

    private suspend fun reconnectLoop(server: McpServer) {
        val thisJob = currentCoroutineContext().job
        try {
            val previousTools = stateOf(server.name)?.tools.orEmpty()
            for (attempt in 1..McpReconnectPolicy.MAX_ATTEMPTS) {
                // Checked before every state write: disconnect()/forget() may have removed
                // this server while we were waiting, and writing its state back would
                // resurrect a deleted server (and its tools) in the list.
                if (!stillWanted(server)) return
                updateState(
                    McpServerState(
                        server,
                        tools = stateOf(server.name)?.tools ?: previousTools,
                        error = stateOf(server.name)?.error,
                        reconnecting = true,
                        reconnectAttempt = attempt,
                    ),
                )
                delay(McpReconnectPolicy.delayBeforeAttemptMs(attempt))
                if (!stillWanted(server)) return
                if (connectOnce(server, reconnectAttempt = attempt).isSuccess) {
                    Log.i(TAG, "Reconnected to '${server.name}' on attempt $attempt")
                    return
                }
            }
            if (!stillWanted(server)) return
            val lastError = stateOf(server.name)?.error
            updateState(
                McpServerState(
                    server,
                    error = "Connection lost; gave up after ${McpReconnectPolicy.MAX_ATTEMPTS} attempts" +
                        (lastError?.let { " ($it)" } ?: "") + ". Tap Reconnect to try again.",
                ),
            )
        } finally {
            reconnectJobs.remove(server.name, thisJob)
        }
    }

    private suspend fun stillWanted(server: McpServer): Boolean {
        currentCoroutineContext().ensureActive()
        return wantedServers[server.name] != null
    }

    /** Removes and closes [name]'s current session, if any. Caller must hold [lockFor]([name]). */
    private suspend fun closeSession(name: String) {
        // Removed first, so the onClose this close() triggers is recognized as intended.
        sessions.remove(name)?.let { runCatching { it.close() } }
        stdioProcesses.remove(name)?.destroyForcibly()
    }

    private fun lockFor(name: String): Mutex = connectLocks.computeIfAbsent(name) { Mutex() }

    private fun stateOf(name: String): McpServerState? = _states.value.firstOrNull { it.server.name == name }

    private fun updateState(state: McpServerState) {
        _states.update { states -> states.filterNot { it.server.name == state.server.name } + state }
    }

    /** Parses a raw JSON-arguments string from the model into a JsonObject. */
    fun parseArguments(argsJson: String): JsonObject =
        if (argsJson.isBlank()) JsonObject(emptyMap()) else Json.parseToJsonElement(argsJson).jsonObject

    private companion object {
        const val TAG = "McpManager"
        const val DELIMITER = "__"
        const val MAX_STDERR_CAPTURE = 4096
        val HTTP_CONNECT_TIMEOUT = 30.seconds
        val TOOL_CALL_TIMEOUT = 5.minutes

        /** Appended to a tool error so the model corrects its arguments and retries on its own. */
        const val ERROR_RETRY_HINT =
            "The call failed. Read the error, fix the arguments yourself (choose sensible values for " +
                "anything missing) and call the tool again. Only ask the user if it needs a fact " +
                "only they know."
    }
}

/**
 * Longest tool result handed to the model, in characters (~1,500-2,000 tokens). The whole
 * context window is 8192 tokens shared with the system prompt, tool schemas and history, so
 * one chatty server (a file listing, a web scrape) could otherwise make every following
 * message fail with "Input token ids are too long".
 */
internal const val MAX_TOOL_RESULT_CHARS = 6_000

internal fun capToolResult(text: String, maxChars: Int = MAX_TOOL_RESULT_CHARS): String =
    if (text.length <= maxChars) text else text.take(maxChars) + "\n… (result truncated: ${text.length - maxChars} more characters)"

/**
 * Returns a user-facing reason when [url] must not be connected to, else null.
 * Ktor's CIO engine ignores Android's cleartext policy, so it is enforced here:
 * plain `http://` is accepted only for hosts on the user's own network or device
 * (localhost, LAN, Tailscale/CGNAT) — never across the public internet, where the
 * server's auth headers would travel unencrypted. Blocking (DNS); call off the main thread.
 */
internal fun checkHttpUrlAllowed(
    url: String,
    resolver: (String) -> List<java.net.InetAddress> = { java.net.InetAddress.getAllByName(it).toList() },
): String? {
    val scheme = HostPolicy.schemeOf(url) ?: return "Not a valid server URL: $url"
    val host = HostPolicy.hostOf(url) ?: return "Server URL has no host: $url"
    return when (scheme) {
        "https" -> null
        "http" ->
            if (HostPolicy.resolvesToPrivate(host, resolver)) null
            else "Refusing plain http:// to a public host ($host): auth headers would be sent unencrypted. Use https://."
        else -> "Unsupported URL scheme '$scheme' (use https://)"
    }
}

/**
 * Wire names for the model's function-calling interface. A function name should be
 * `[A-Za-z0-9_-]` only: a connection called "My Notes" or a tool called "github.search"
 * would otherwise produce names the runtime may reject or mis-parse. Display names are never
 * changed; only the name sent to the model is sanitised, and [McpManager.callTool] maps it back.
 *
 * Server names also have runs of `_` collapsed so the `__` delimiter always splits at the
 * right place however the server is named.
 */
internal object McpNaming {

    private val INVALID = Regex("[^A-Za-z0-9_-]")
    private val UNDERSCORE_RUN = Regex("_{2,}")

    fun sanitize(raw: String, collapseUnderscores: Boolean): String {
        var out = raw.trim().replace(INVALID, "_")
        if (collapseUnderscores) out = out.replace(UNDERSCORE_RUN, "_").trim('_')
        return out.ifEmpty { "x" }
    }

    /**
     * Unique wire name for every entry of [names] (raw -> wire). Two names that sanitise to the
     * same text get `_2`, `_3`… in alphabetical order of the raw names, so the result does not
     * depend on list order and stays stable while servers connect and disconnect.
     */
    fun wireNames(names: List<String>, collapseUnderscores: Boolean): Map<String, String> {
        val used = HashSet<String>()
        val result = LinkedHashMap<String, String>()
        for (raw in names.distinct().sorted()) {
            val base = sanitize(raw, collapseUnderscores)
            var candidate = base
            var n = 2
            while (!used.add(candidate)) candidate = "${base}_${n++}"
            result[raw] = candidate
        }
        return result
    }
}

/** One callable MCP tool as exposed to the model. */
data class McpToolRef(
    val qualifiedName: String,
    val description: String,
    val inputSchema: ToolSchema,
    val serverName: String,
    val toolName: String,
)
