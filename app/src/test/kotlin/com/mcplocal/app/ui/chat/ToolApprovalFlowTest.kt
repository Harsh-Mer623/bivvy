package com.mcplocal.app.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class ToolApprovalFlowTest {

    @Test
    fun `a pre-approved tool executes without asking`() {
        assertEquals(ToolGateDecision.EXECUTE, decideToolGate(storedAllowed = true))
    }

    @Test
    fun `an unresolved tool must ask the user`() {
        assertEquals(ToolGateDecision.ASK, decideToolGate(storedAllowed = null))
    }
}
