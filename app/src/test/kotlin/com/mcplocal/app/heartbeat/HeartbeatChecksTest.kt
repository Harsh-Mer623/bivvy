package com.mcplocal.app.heartbeat

import com.mcplocal.app.data.Memory
import com.mcplocal.app.data.MemoryRepository
import com.mcplocal.app.mcp.McpServer
import com.mcplocal.app.mcp.McpServerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HeartbeatChecksTest {

    @Test
    fun `no memories means nothing to report`() {
        assertNull(reviewMemories(emptyList()))
    }

    @Test
    fun `a memory one hit away from promotion is flagged`() {
        val almostPromoted = Memory("Loves coffee", "preference", hitCount = MemoryRepository.PROMOTION_HITS - 1)
        val report = reviewMemories(listOf(almostPromoted))
        assertTrue(report != null && report.contains("Loves coffee"))
    }

    @Test
    fun `near-duplicate memories are flagged`() {
        val a = Memory("User's name is Alex", "fact")
        val b = Memory("user's name is alex", "fact")
        val report = reviewMemories(listOf(a, b))
        assertTrue(report != null && report.contains("duplicate", ignoreCase = true))
    }

    @Test
    fun `distinct, low-hitcount memories produce no report`() {
        val memories = listOf(Memory("Likes tea", "preference"), Memory("Works at Acme", "fact"))
        assertNull(reviewMemories(memories))
    }

    @Test
    fun `no enabled servers means nothing to report`() {
        assertNull(checkServerHealth(emptyList()))
    }

    @Test
    fun `an enabled server with an error is flagged by name`() {
        val states = listOf(McpServerState(McpServer(name = "acme", url = "https://acme.example"), connected = false, error = "timeout"))
        val report = checkServerHealth(states)
        assertEquals(true, report?.contains("acme"))
    }

    @Test
    fun `a connected server with no error produces no report`() {
        val states = listOf(McpServerState(McpServer(name = "acme", url = "https://acme.example"), connected = true))
        assertNull(checkServerHealth(states))
    }
}
