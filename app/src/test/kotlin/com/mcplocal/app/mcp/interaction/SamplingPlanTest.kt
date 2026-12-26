package com.mcplocal.app.mcp.interaction

import com.mcplocal.app.llm.SamplingTurn
import io.modelcontextprotocol.kotlin.sdk.types.CreateMessageRequest
import io.modelcontextprotocol.kotlin.sdk.types.CreateMessageRequestParams
import io.modelcontextprotocol.kotlin.sdk.types.ImageContent
import io.modelcontextprotocol.kotlin.sdk.types.McpException
import io.modelcontextprotocol.kotlin.sdk.types.RPCError
import io.modelcontextprotocol.kotlin.sdk.types.Role
import io.modelcontextprotocol.kotlin.sdk.types.SamplingMessage
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SamplingPlanTest {

    private fun request(vararg messages: SamplingMessage, maxTokens: Int = 200, systemPrompt: String? = null) =
        CreateMessageRequest(CreateMessageRequestParams(maxTokens = maxTokens, messages = messages.toList(), systemPrompt = systemPrompt))

    private fun user(text: String) = SamplingMessage(Role.User, TextContent(text))
    private fun assistant(text: String) = SamplingMessage(Role.Assistant, TextContent(text))

    @Test
    fun `last user message is the prompt and earlier turns become history`() {
        val plan = planSampling(
            request(user("Hi"), assistant("Hello!"), user("Summarize this page"), systemPrompt = "Be brief"),
        )

        assertEquals("Summarize this page", plan.prompt)
        assertEquals(listOf(SamplingTurn(true, "Hi"), SamplingTurn(false, "Hello!")), plan.history)
        assertEquals("Be brief", plan.systemPrompt)
        assertTrue(plan.preview.contains("Be brief"))
        assertTrue(plan.preview.contains("Summarize this page"))
    }

    @Test
    fun `output budget is the server's maxTokens capped by the app`() {
        assertEquals(200, planSampling(request(user("x"), maxTokens = 200)).maxOutputTokens)
        assertEquals(MAX_SAMPLING_OUTPUT_TOKENS, planSampling(request(user("x"), maxTokens = 50_000)).maxOutputTokens)
    }

    @Test
    fun `image content is rejected with invalid params`() {
        assertInvalid(request(SamplingMessage(Role.User, ImageContent(data = "AAAA", mimeType = "image/png"))))
    }

    @Test
    fun `a conversation ending with the assistant is rejected`() {
        assertInvalid(request(user("Hi"), assistant("Hello")))
    }

    @Test
    fun `a non-positive token budget is rejected`() {
        assertInvalid(request(user("Hi"), maxTokens = 0))
    }

    @Test
    fun `a long prompt is shortened in the preview only`() {
        val long = "a".repeat(2_000)
        val plan = planSampling(request(user(long)))

        assertEquals(long, plan.prompt)
        assertTrue(plan.preview.length < 1_000)
    }

    private fun assertInvalid(request: CreateMessageRequest) {
        try {
            planSampling(request)
            fail("Expected McpException")
        } catch (e: McpException) {
            assertEquals(RPCError.ErrorCode.INVALID_PARAMS, e.code)
        }
    }
}
