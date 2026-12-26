package com.mcplocal.app.heartbeat

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeartbeatPolicyTest {

    @Test
    fun `identical finding is not repeated within twelve hours`() {
        val text = "MCP server(s) not connected: x"
        val hour = 60 * 60 * 1000L
        assertTrue(isDuplicateRecentFinding(text.hashCode(), lastAt = 0, text = text, now = hour))
        assertFalse(isDuplicateRecentFinding(text.hashCode(), lastAt = 0, text = text, now = 13 * hour))
        assertFalse(isDuplicateRecentFinding("other".hashCode(), lastAt = 0, text = text, now = hour))
        assertFalse(isDuplicateRecentFinding(0, lastAt = 0, text = text, now = hour))
    }
}
