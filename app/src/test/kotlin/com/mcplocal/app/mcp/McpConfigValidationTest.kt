package com.mcplocal.app.mcp

import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpConfigValidationTest {

    private fun valid(raw: String) = checkServerUrl(raw) as UrlCheck.Valid
    private fun invalid(raw: String) = (checkServerUrl(raw) as UrlCheck.Invalid).reason

    @Test fun `https address is accepted untouched`() {
        val v = valid("  https://mcp.deepwiki.com/mcp ")
        assertEquals("https://mcp.deepwiki.com/mcp", v.url)
        assertNull(v.warning)
    }

    @Test fun `bare host gets https`() = assertEquals("https://example.com/mcp", valid("example.com/mcp").url)

    @Test fun `plain http is rejected for public hosts`() {
        assertTrue(invalid("http://example.com/mcp").contains("https://"))
    }

    @Test fun `plain http is allowed with a warning on localhost and LAN`() {
        listOf("http://localhost:3000/mcp", "http://192.168.1.20:8080/mcp", "http://10.0.0.5/mcp", "http://172.16.4.2/mcp", "http://nas.local/mcp")
            .forEach { assertTrue(it, valid(it).warning != null) }
        assertTrue(valid("http://localhost:3000").warning!!.contains("this phone"))
    }

    @Test fun `172 outside the private range is public`() {
        invalid("http://172.32.0.1/mcp")
        invalid("http://8.8.8.8/mcp")
    }

    @Test fun `other schemes, spaces, credentials and commands are rejected with a reason`() {
        assertTrue(invalid("ftp://example.com").contains("https://"))
        assertTrue(invalid("https://exa mple.com").contains("spaces"))
        assertTrue(invalid("https://user:pw@example.com/mcp").contains("password"))
        assertTrue(invalid("npx -y @scope/server").contains("command"))
        assertEquals("Enter the server address.", invalid("   "))
    }

    @Test fun `url identity ignores case, trailing slash and default differences`() {
        assertEquals(urlIdentity("https://Example.com/mcp/"), urlIdentity("https://example.com/mcp"))
        assertTrue(urlIdentity("https://example.com/a") != urlIdentity("https://example.com/b"))
        assertTrue(urlIdentity("https://example.com:8443/mcp") != urlIdentity("https://example.com/mcp"))
    }

    @Test fun `names are suggested from the host`() {
        assertEquals("Deepwiki", suggestNameFromUrl("https://mcp.deepwiki.com/mcp"))
        assertEquals("Example", suggestNameFromUrl("www.example.com"))
        assertEquals("192.168.1.5", suggestNameFromUrl("http://192.168.1.5:80/mcp"))
        assertEquals("", suggestNameFromUrl(""))
    }

    @Test fun `connection names reject blanks, double underscores, long and duplicate names`() {
        val existing = listOf("DeepWiki")
        assertNull(checkConnectionName("Weather", existing))
        assertTrue(checkConnectionName("  ", existing)!!.contains("name"))
        assertTrue(checkConnectionName("a__b", existing)!!.contains("__"))
        assertTrue(checkConnectionName("x".repeat(41), existing)!!.contains("40"))
        assertTrue(checkConnectionName("deepwiki", existing)!!.contains("already"))
        assertEquals("a_b", sanitizeConnectionName("a___b"))
        assertNull(sanitizeConnectionName("   "))
    }

    @Test fun `a bare token becomes a bearer Authorization header`() {
        val ok = buildHeaders("abc123", emptyList()) as HeadersResult.Ok
        assertEquals(mapOf("Authorization" to "Bearer abc123"), ok.headers)
        val kept = buildHeaders("Basic Zm9v", emptyList()) as HeadersResult.Ok
        assertEquals("Basic Zm9v", kept.headers["Authorization"])
    }

    @Test fun `header rows are validated`() {
        assertTrue(buildHeaders("", listOf("" to "")) is HeadersResult.Ok)
        assertTrue(buildHeaders("", listOf("bad name" to "v")) is HeadersResult.Error)
        assertTrue(buildHeaders("", listOf("X-Key" to "")) is HeadersResult.Error)
        assertTrue(buildHeaders("", listOf("" to "v")) is HeadersResult.Error)
        assertTrue(buildHeaders("", listOf("Content-Type" to "x")) is HeadersResult.Error)
        assertTrue(buildHeaders("", listOf("X-Key" to "a\nb")) is HeadersResult.Error)
        assertTrue(buildHeaders("tok", listOf("authorization" to "x")) is HeadersResult.Error)
        assertTrue(buildHeaders("", listOf("X-A" to "1", "x-a" to "2")) is HeadersResult.Error)
        val ok = buildHeaders("", listOf(" X-Api-Key " to " secret ")) as HeadersResult.Ok
        assertEquals(mapOf("X-Api-Key" to "secret"), ok.headers)
    }

    @Test fun `failures map to plain-language kinds`() {
        fun kind(m: String) = describeConnectionError(m).kind
        assertEquals(ProblemKind.UnknownHost, kind("Unable to resolve host \"x.example\": No address associated with hostname"))
        assertEquals(ProblemKind.Timeout, kind("Timed out after 30s connecting to https://x"))
        assertEquals(ProblemKind.Refused, kind("failed to connect to /10.0.0.2 (port 80): connection refused"))
        assertEquals(ProblemKind.NeedsAuth, kind("Streamable HTTP error: Error POSTing to endpoint (HTTP 401): unauthorized"))
        assertEquals(ProblemKind.Forbidden, kind("HTTP 403 Forbidden"))
        assertEquals(ProblemKind.NotFound, kind("HTTP 404"))
        assertEquals(ProblemKind.NotMcp, kind("Expected start of the object '{', but had '<' instead"))
        assertEquals(ProblemKind.Cleartext, kind("CLEARTEXT communication to 192.168.1.2 not permitted by network security policy"))
        assertEquals(ProblemKind.Tls, kind("javax.net.ssl.SSLHandshakeException: Trust anchor for certification path not found."))
        assertEquals(ProblemKind.ServerError, kind("HTTP 503 Service Unavailable"))
        assertEquals(ProblemKind.Sandbox, kind("Sandbox not ready: download failed"))
        assertEquals(ProblemKind.Dropped, kind("Connection lost; gave up after 8 attempts. Tap Reconnect to try again."))
        assertEquals(ProblemKind.Unknown, kind("something odd"))
        assertEquals(ProblemKind.Unknown, describeConnectionError(null as String?).kind)
    }

    @Test fun `an inner reason beats the generic gave-up wording`() {
        assertEquals(ProblemKind.UnknownHost, describeConnectionError("Connection lost; gave up after 8 attempts (Unable to resolve host \"x\"). Tap Reconnect").kind)
    }

    @Test fun `exceptions are classified through their cause chain`() {
        assertEquals(ProblemKind.UnknownHost, describeConnectionError(RuntimeException("boom", UnknownHostException("x.example"))).kind)
        assertEquals(ProblemKind.Tls, describeConnectionError(IllegalStateException("x", SSLHandshakeException("bad"))).kind)
        assertEquals("bad", describeConnectionError(SSLHandshakeException("bad")).detail)
    }

    @Test fun `port numbers containing 401 are not an auth failure`() {
        assertEquals(ProblemKind.Refused, describeConnectionError("failed to connect to host:4401 connection refused").kind)
    }
}
