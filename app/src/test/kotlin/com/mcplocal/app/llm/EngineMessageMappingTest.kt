package com.mcplocal.app.llm

import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.ToolCall
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * [Message]'s own constructor is Kotlin-`internal` to the litertlm module
 * (invisible here even though it's public at the JVM level), so these tests
 * build fixtures via the public [Message.Companion.model] factory instead.
 */
class EngineMessageMappingTest {

    @Test
    fun `text-only delta maps to empty tool calls`() {
        val message = Message.model(Contents.of(listOf(Content.Text("hello"))), emptyList(), emptyMap())

        val mapped = message.toEngineMessage()

        assertEquals("hello", mapped.text)
        assertEquals(emptyList<EngineToolCall>(), mapped.toolCalls)
    }

    @Test
    fun `delta with a tool call maps name and arguments`() {
        val call = ToolCall("get_current_weather", mapOf("city" to "London"))
        val message = Message.model(Contents.of(emptyList()), listOf(call), emptyMap())

        val mapped = message.toEngineMessage()

        assertEquals("", mapped.text)
        assertEquals(listOf(EngineToolCall("get_current_weather", mapOf("city" to "London"))), mapped.toolCalls)
    }

    @Test
    fun `non-text content is ignored, not concatenated as garbage`() {
        val message = Message.model(
            Contents.of(listOf(Content.Text("a"), Content.ToolResponse("x", "y"), Content.Text("b"))),
            emptyList(),
            emptyMap(),
        )

        val mapped = message.toEngineMessage()

        assertEquals("ab", mapped.text)
    }
}
