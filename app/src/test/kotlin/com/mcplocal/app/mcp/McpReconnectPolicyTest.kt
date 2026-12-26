package com.mcplocal.app.mcp

import io.modelcontextprotocol.kotlin.sdk.client.StreamableHttpError
import io.modelcontextprotocol.kotlin.sdk.types.McpException
import io.modelcontextprotocol.kotlin.sdk.types.RPCError
import java.io.IOException
import java.net.ConnectException
import kotlin.coroutines.cancellation.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McpReconnectPolicyTest {

    @Test
    fun `delays double from two seconds and cap at one minute`() {
        val delays = (1..McpReconnectPolicy.MAX_ATTEMPTS).map(McpReconnectPolicy::delayBeforeAttemptMs)
        assertEquals(listOf(2_000L, 4_000L, 8_000L, 16_000L, 32_000L, 60_000L, 60_000L, 60_000L), delays)
    }

    @Test
    fun `a very high attempt number stays capped instead of overflowing`() {
        assertEquals(60_000L, McpReconnectPolicy.delayBeforeAttemptMs(1_000))
    }

    @Test
    fun `network and closed-connection failures trigger a reconnect`() {
        assertTrue(McpReconnectPolicy.isConnectionFailure(IOException("reset")))
        assertTrue(McpReconnectPolicy.isConnectionFailure(ConnectException("refused")))
        assertTrue(McpReconnectPolicy.isConnectionFailure(McpException(RPCError.ErrorCode.CONNECTION_CLOSED, "closed")))
        assertTrue(McpReconnectPolicy.isConnectionFailure(IllegalStateException("Not connected")))
        assertTrue(McpReconnectPolicy.isConnectionFailure(RuntimeException("wrapped", IOException("inner"))))
    }

    @Test
    fun `expired session and server errors trigger a reconnect`() {
        assertTrue(McpReconnectPolicy.isConnectionFailure(StreamableHttpError(404, "session not found")))
        assertTrue(McpReconnectPolicy.isConnectionFailure(StreamableHttpError(503, "unavailable")))
        assertTrue(McpReconnectPolicy.isConnectionFailure(StreamableHttpError(null, "stream broke")))
    }

    @Test
    fun `answers from the server do not trigger a reconnect`() {
        assertFalse(McpReconnectPolicy.isConnectionFailure(McpException(RPCError.ErrorCode.INVALID_PARAMS, "bad args")))
        assertFalse(McpReconnectPolicy.isConnectionFailure(McpException(RPCError.ErrorCode.REQUEST_TIMEOUT, "slow")))
        assertFalse(McpReconnectPolicy.isConnectionFailure(StreamableHttpError(401, "unauthorized")))
        assertFalse(McpReconnectPolicy.isConnectionFailure(StreamableHttpError(400, "bad request")))
        assertFalse(McpReconnectPolicy.isConnectionFailure(IllegalStateException("something else")))
    }

    @Test
    fun `cancellation is never treated as a lost connection`() {
        assertFalse(McpReconnectPolicy.isConnectionFailure(CancellationException("user pressed stop")))
    }
}
