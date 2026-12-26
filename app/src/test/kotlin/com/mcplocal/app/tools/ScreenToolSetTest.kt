package com.mcplocal.app.tools

import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenToolSetTest {

    private val toolSet = ScreenToolSet()

    @Test
    fun `a valid spec is accepted and published`() {
        val result = toolSet.renderScreen("""{"title":"Hi","components":[]}""")
        assertEquals("rendered", result["status"])
        assertEquals("Hi", toolSet.lastRenderedScreen.value?.title)
    }

    @Test
    fun `an invalid spec reports why instead of crashing`() {
        val result = toolSet.renderScreen("not json")
        assertEquals("invalid", result["status"])
    }

    @Test
    fun `consumeScreen clears the pending screen`() {
        toolSet.renderScreen("""{"title":"Hi","components":[]}""")
        toolSet.consumeScreen()
        assertEquals(null, toolSet.lastRenderedScreen.value)
    }
}
