package com.mcplocal.app.mcp

import io.modelcontextprotocol.kotlin.sdk.client.StreamableHttpError
import io.modelcontextprotocol.kotlin.sdk.types.McpException
import io.modelcontextprotocol.kotlin.sdk.types.RPCError
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException

/**
 * Pure rules for automatic MCP reconnection (Phase 2, F5). Kept apart from
 * [McpManager]'s coroutine plumbing so they can be unit-tested directly.
 */
internal object McpReconnectPolicy {

    /** Automatic attempts before a server is marked failed and left for the manual Reconnect button. */
    const val MAX_ATTEMPTS = 8

    private const val BASE_DELAY_MS = 2_000L
    private const val MAX_DELAY_MS = 60_000L

    /**
     * Wait before automatic attempt [attempt] (1-based): 2s, 4s, 8s, 16s, 32s,
     * then capped at 60s. Eight attempts span roughly four minutes, long
     * enough to ride out a lift ride or a flight-mode toggle.
     */
    fun delayBeforeAttemptMs(attempt: Int): Long {
        require(attempt >= 1) { "attempt is 1-based, got $attempt" }
        val exponent = (attempt - 1).coerceAtMost(30)
        return (BASE_DELAY_MS shl exponent).coerceAtMost(MAX_DELAY_MS)
    }

    /**
     * True when [error] from a request means the connection itself is gone,
     * so reconnecting can help. False when the server did answer (a JSON-RPC
     * error, a request timeout, an auth rejection): reconnecting would not
     * change that answer, and tearing down a working session for it would
     * only make things worse.
     */
    fun isConnectionFailure(error: Throwable): Boolean = when (error) {
        is CancellationException -> false
        is McpException -> error.code == RPCError.ErrorCode.CONNECTION_CLOSED
        // 404: the server forgot our session (spec: the client must start a new one).
        // 5xx / no status: the server or the network is down. 401/403 and other 4xx
        // are real answers that a reconnect cannot fix.
        is StreamableHttpError -> error.code == null || error.code == HTTP_NOT_FOUND || (error.code ?: 0) >= HTTP_SERVER_ERROR
        is IOException -> true
        // Protocol.request() on a client whose transport is already gone.
        is IllegalStateException -> error.message == "Not connected"
        else -> error.cause?.let(::isConnectionFailure) ?: false
    }

    private const val HTTP_NOT_FOUND = 404
    private const val HTTP_SERVER_ERROR = 500
}
