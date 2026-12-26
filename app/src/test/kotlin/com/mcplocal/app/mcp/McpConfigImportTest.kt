package com.mcplocal.app.mcp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpConfigImportTest {

    private fun parse(s: String) = parseMcpServerConfigDetailed(s)

    @Test fun `claude desktop style config with remote and local servers`() {
        val r = parse(
            """{ "mcpServers": {
              "weather": { "url": "https://w.example.com/mcp", "headers": { "X-Key": "k" } },
              "files": { "command": "npx", "args": ["-y", "@x/server"], "env": { "TOKEN": "t" } }
            } }""",
        )
        assertEquals(2, r.servers.size)
        val weather = r.servers[0].server
        assertEquals("https://w.example.com/mcp", weather.url)
        assertEquals(mapOf("X-Key" to "k"), weather.headers)
        val files = r.servers[1].server
        assertTrue(files.isStdio)
        assertEquals(listOf("-y", "@x/server"), files.args)
        assertEquals(mapOf("TOKEN" to "t"), files.env)
        assertNull(r.error)
    }

    @Test fun `vs code servers key and unwrapped single server`() {
        assertEquals(1, parse("""{"servers": {"a": {"url": "https://a.example.com/mcp"}}}""").servers.size)
        val single = parse("""{"url": "https://mcp.deepwiki.com/mcp"}""").servers.single().server
        assertEquals("Deepwiki", single.name)
    }

    @Test fun `bare address pasted in the config box`() {
        assertEquals("https://x.example.com/mcp", parse("  https://x.example.com/mcp ").servers.single().server.url)
    }

    @Test fun `serverUrl and httpUrl aliases and disabled flag`() {
        val r = parse("""{"mcpServers": {"a": {"serverUrl": "https://a.example.com/mcp", "disabled": true}, "b": {"httpUrl": "https://b.example.com/mcp"}}}""")
        assertFalse(r.servers[0].server.enabled)
        assertEquals("https://b.example.com/mcp", r.servers[1].server.url)
    }

    @Test fun `smart quotes, fences, comments and trailing commas are tolerated`() {
        val text = "```json\n{ \u201CmcpServers\u201D: { \u201Ca\u201D: { \u201Curl\u201D: \u201Chttps://a.example.com/mcp\u201D, }, } // note\n}\n```"
        assertEquals(1, parse(text).servers.size)
    }

    @Test fun `mcp-remote wrapper becomes a remote connection`() {
        val r = parse("""{"mcpServers": {"notion": {"command": "npx", "args": ["-y", "mcp-remote@latest", "https://x.example.com/mcp", "--header", "Authorization: Bearer abc"]}}}""")
        val s = r.servers.single()
        assertFalse(s.server.isStdio)
        assertEquals("https://x.example.com/mcp", s.server.url)
        assertEquals("Bearer abc", s.server.headers["Authorization"])
        assertTrue(s.notes.isNotEmpty())
    }

    @Test fun `sse addresses get a note but are kept`() {
        val s = parse("""{"mcpServers": {"a": {"type": "sse", "url": "https://a.example.com/sse"}}}""").servers.single()
        assertTrue(s.notes.any { it.contains("SSE") })
    }

    @Test fun `plain http to a public host is skipped with a reason, LAN is kept with a warning`() {
        val r = parse("""{"mcpServers": {"bad": {"url": "http://example.com/mcp"}, "lan": {"url": "http://192.168.1.4/mcp"}}}""")
        assertEquals(listOf("lan"), r.servers.map { it.server.name })
        assertTrue(r.servers.single().notes.isNotEmpty())
        assertEquals("bad", r.problems.single().name)
    }

    @Test fun `entries without url or command, and non-objects, are reported not dropped silently`() {
        val r = parse("""{"mcpServers": {"ok": {"url": "https://a.example.com/mcp"}, "empty": {}, "str": "x"}}""")
        assertEquals(1, r.servers.size)
        assertEquals(setOf("empty", "str"), r.problems.map { it.name }.toSet())
    }

    @Test fun `header placeholders are rejected rather than saved literally`() {
        val r = parse("""{"mcpServers": {"a": {"url": "https://a.example.com/mcp", "headers": {"Authorization": "Bearer ${'$'}{TOKEN}"}}}}""")
        assertTrue(r.servers.isEmpty())
        assertNotNull(r.error)
    }

    @Test fun `double underscores in names are sanitized`() {
        assertEquals("my_server", parse("""{"mcpServers": {"my__server": {"url": "https://a.example.com/mcp"}}}""").servers.single().server.name)
    }

    @Test fun `garbage never throws and explains itself`() {
        listOf("", "   ", "not json", "[1,2]", "{}", """{"mcpServers": []}""", """{"mcpServers": {"a": {"command": {"x": 1}}}}""", """{"a": {"command": "npx", "args": [{"x":1}, 2, null]}}""")
            .forEach { parse(it) }
        assertNotNull(parse("not json").error)
        assertNotNull(parse("{}").error)
        assertEquals(listOf("2"), parse("""{"a": {"command": "npx", "args": [{"x":1}, 2, null]}}""").servers.single().server.args)
    }

    @Test fun `legacy list function still returns just the servers`() {
        assertEquals(1, parseMcpServerConfig("""{"url": "https://a.example.com/mcp"}""").size)
    }
}
