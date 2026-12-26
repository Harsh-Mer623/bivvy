package com.mcplocal.app.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WebToolSetTest {

    @Test
    fun `stripHtmlToText removes tags and collapses whitespace`() {
        val html = "<html><body><h1>Title</h1>\n<p>Hello   world</p></body></html>"
        assertEquals("Title Hello world", stripHtmlToText(html))
    }

    @Test
    fun `stripHtmlToText drops script and style content entirely`() {
        val html = "<style>.x{color:red}</style><script>evil()</script><p>Safe text</p>"
        assertEquals("Safe text", stripHtmlToText(html))
    }

    @Test
    fun `truncate leaves short text untouched`() {
        assertEquals("short", truncate("short", maxChars = 100))
    }

    @Test
    fun `truncate cuts long text and marks it as cut`() {
        val long = "a".repeat(200)
        val result = truncate(long, maxChars = 50)
        assertEquals(50 + "… (truncated)".length, result.length)
        assertTrue(result.endsWith("… (truncated)"))
    }
}
