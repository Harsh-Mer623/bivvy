package com.mcplocal.app.data

import android.content.Context
import java.io.File
import kotlin.io.path.createTempDirectory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class ToolApprovalStoreTest {

    private lateinit var tempDir: File
    private lateinit var context: Context

    @Before
    fun setUp() {
        tempDir = createTempDirectory(prefix = "tool_approval_test").toFile()
        context = mock(Context::class.java)
        `when`(context.filesDir).thenReturn(tempDir)
    }

    @Test
    fun `unknown tool is unresolved by default`() {
        val store = ToolApprovalStore(context, preApproved = emptySet())
        assertNull(store.isAllowed("web_search"))
    }

    @Test
    fun `pre-approved tools are allowed from construction`() {
        val store = ToolApprovalStore(context, preApproved = setOf("notify"))
        assertEquals(true, store.isAllowed("notify"))
        assertTrue(store.alwaysAllowed.value.contains("notify"))
    }

    @Test
    fun `setAlwaysAllowed persists across a new instance reading the same directory`() {
        val first = ToolApprovalStore(context, preApproved = emptySet())
        first.setAlwaysAllowed("acme_mcp__get_price")

        val second = ToolApprovalStore(context, preApproved = emptySet())

        assertEquals(true, second.isAllowed("acme_mcp__get_price"))
    }

    @Test
    fun `reset clears a previously always-allowed tool back to ask`() {
        val store = ToolApprovalStore(context, preApproved = emptySet())
        store.setAlwaysAllowed("acme_mcp__get_price")

        store.reset("acme_mcp__get_price")

        assertNull(store.isAllowed("acme_mcp__get_price"))
    }

    @Test
    fun `revoking a built-in default survives a restart`() {
        val defaults = setOf("notify", "set_alarm")
        val first = ToolApprovalStore(context, preApproved = defaults)
        first.reset("notify")
        assertNull(first.isAllowed("notify"))

        val second = ToolApprovalStore(context, preApproved = defaults)

        assertNull(second.isAllowed("notify"))
        assertEquals(true, second.isAllowed("set_alarm"))
    }

    @Test
    fun `a revoked default can be allowed again`() {
        val defaults = setOf("notify")
        val store = ToolApprovalStore(context, preApproved = defaults)
        store.reset("notify")
        store.setAlwaysAllowed("notify")

        assertEquals(true, ToolApprovalStore(context, preApproved = defaults).isAllowed("notify"))
    }

    @Test
    fun `old bare-array file is still read`() {
        File(tempDir, "tool_approvals.json").writeText("""["acme__get_price"]""")

        val store = ToolApprovalStore(context, preApproved = emptySet())

        assertEquals(true, store.isAllowed("acme__get_price"))
    }

    @Test
    fun `corrupt file falls back to defaults without crashing`() {
        File(tempDir, "tool_approvals.json").writeText("{{{")

        val store = ToolApprovalStore(context, preApproved = setOf("notify"))

        assertEquals(true, store.isAllowed("notify"))
        assertNull(store.isAllowed("anything_else"))
        assertTrue(File(tempDir, "tool_approvals.json.corrupt").exists())
    }

    @Test
    fun `resetAll forgets user choices and revocations`() {
        val defaults = setOf("notify")
        val store = ToolApprovalStore(context, preApproved = defaults)
        store.setAlwaysAllowed("web")
        store.reset("notify")
        store.resetAll()

        val fresh = ToolApprovalStore(context, preApproved = defaults)
        assertEquals(true, fresh.isAllowed("notify"))
        assertNull(fresh.isAllowed("web"))
    }

    @Test
    fun `labels are readable for built-ins, connection tools and sampling grants`() {
        assertEquals("Set alarms", ToolApprovalStore.describe("set_alarm").title)
        val mcp = ToolApprovalStore.describe("acme__get_price")
        assertEquals("Get price", mcp.title)
        assertTrue(mcp.detail!!.contains("acme"))
        assertTrue(ToolApprovalStore.describe(ToolApprovalStore.samplingKey("acme")).title.contains("acme"))
        assertEquals("Some tool", ToolApprovalStore.describe("some_tool").title)
    }
}
