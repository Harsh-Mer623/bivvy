package com.mcplocal.app.tools

import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebPolicyTest {

    private val publicIp = InetAddress.getByAddress(byteArrayOf(93.toByte(), 184.toByte(), 216.toByte(), 34))
    private val lanIp = InetAddress.getByAddress(byteArrayOf(192.toByte(), 168.toByte(), 1, 1))

    private fun check(url: String, resolved: InetAddress = publicIp) =
        WebToolSet.checkUrl(url, resolver = { listOf(resolved) })

    @Test
    fun `https urls to public hosts pass unchanged`() {
        assertEquals("https://example.com/a?b=1", check("https://example.com/a?b=1"))
    }

    @Test
    fun `http is upgraded to https`() {
        assertEquals("https://example.com/x", check("http://example.com/x"))
    }

    @Test
    fun `other schemes are refused`() {
        assertNull(check("file:///data/data/com.mcplocal.app/files/settings.json"))
        assertNull(check("ftp://example.com/x"))
        assertNull(check("javascript:alert(1)"))
        assertNull(check("not a url"))
    }

    @Test
    fun `credentials in the url are refused`() {
        assertNull(check("https://user:pw@example.com/"))
    }

    @Test
    fun `local and private destinations are refused`() {
        assertNull(check("https://localhost:8080/"))
        assertNull(check("https://192.168.1.1/admin", resolved = lanIp))
        assertNull(check("https://innocent.example.com/", resolved = lanIp)) // DNS points at the LAN
        assertNull(check("https://router/"))
    }

    @Test
    fun `redirect locations are resolved against the current url`() {
        assertEquals("https://example.com/b", WebToolSet.resolveLocation("https://example.com/a/x", "/b"))
        assertEquals("https://other.org/z", WebToolSet.resolveLocation("https://example.com/a", "https://other.org/z"))
    }

    @Test
    fun `only text-like content types are read`() {
        assertTrue(WebToolSet.isTextLike("text", "html"))
        assertTrue(WebToolSet.isTextLike("application", "json"))
        assertTrue(WebToolSet.isTextLike("application", "ld+json"))
        assertTrue(!WebToolSet.isTextLike("image", "png"))
        assertTrue(!WebToolSet.isTextLike("application", "octet-stream"))
    }

    @Test
    fun `entities are decoded and comments dropped`() {
        assertEquals("Tom & Jerry <3 \"x\" é", stripHtmlToText("<!-- hidden --><p>Tom &amp; Jerry &lt;3 &quot;x&quot; &#233;</p>"))
    }

    @Test
    fun `result cap leaves room in an 8k-token context`() {
        assertTrue(WebToolSet.MAX_RESULT_CHARS <= 8_000)
    }
}
