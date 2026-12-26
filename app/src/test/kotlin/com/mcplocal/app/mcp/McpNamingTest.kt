package com.mcplocal.app.mcp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class McpNamingTest {

    private val valid = Regex("[A-Za-z0-9_-]+")

    @Test
    fun `spaces and punctuation become underscores`() {
        assertEquals("My_Notes", McpNaming.sanitize("My Notes", collapseUnderscores = true))
        assertEquals("github_search", McpNaming.sanitize("github.search", collapseUnderscores = false))
    }

    @Test
    fun `server names never contain the delimiter`() {
        val wire = McpNaming.sanitize("a__b ___ c", collapseUnderscores = true)
        assertTrue("__" !in wire)
        assertTrue(valid.matches(wire))
    }

    @Test
    fun `empty or symbol-only names still produce a valid name`() {
        assertTrue(valid.matches(McpNaming.sanitize("", true)))
        assertTrue(valid.matches(McpNaming.sanitize("日本語", true)))
    }

    @Test
    fun `colliding names get stable distinct suffixes regardless of order`() {
        val one = McpNaming.wireNames(listOf("My Notes", "My_Notes"), true)
        val two = McpNaming.wireNames(listOf("My_Notes", "My Notes"), true)
        assertEquals(one, two)
        assertEquals(2, one.values.toSet().size)
        assertTrue(one.values.all { valid.matches(it) })
    }

    @Test
    fun `wire name round trips through the delimiter split`() {
        val server = McpNaming.wireNames(listOf("My Notes"), true).getValue("My Notes")
        val tool = McpNaming.wireNames(listOf("search.notes__v2"), false).getValue("search.notes__v2")
        val qualified = "${server}__$tool"
        assertEquals(server, qualified.substringBefore("__"))
        assertEquals(tool, qualified.substringAfter("__"))
    }
}
