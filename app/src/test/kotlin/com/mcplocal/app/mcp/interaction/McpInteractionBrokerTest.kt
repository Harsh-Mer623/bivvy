package com.mcplocal.app.mcp.interaction

import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpInteractionBrokerTest {

    @Test
    fun `an answer resolves the shown request and clears it`() = runTest {
        val broker = McpInteractionBroker()
        val pending = async { broker.askSamplingApproval("weather", "Prompt: hi", 100) }
        runCurrent()

        val shown = broker.current.value as McpInteraction.SamplingApproval
        assertEquals("weather", shown.serverName)
        broker.answerSampling(shown.id, SamplingDecision.ALWAYS_ALLOW_SERVER)

        assertEquals(SamplingDecision.ALWAYS_ALLOW_SERVER, pending.await())
        assertNull(broker.current.value)
    }

    @Test
    fun `requests queue and are shown one at a time`() = runTest {
        val broker = McpInteractionBroker()
        val first = async { broker.askElicitation("a", "First?", emptyList()) }
        val second = async { broker.askElicitation("b", "Second?", emptyList()) }
        runCurrent()

        val shownFirst = broker.current.value!!
        assertEquals("a", shownFirst.serverName)
        broker.answerElicitation(shownFirst.id, ElicitationAnswer.Decline)
        runCurrent()

        val shownSecond = broker.current.value!!
        assertEquals("b", shownSecond.serverName)
        broker.answerElicitation(shownSecond.id, ElicitationAnswer.Submit(JsonObject(emptyMap())))

        assertEquals(ElicitationAnswer.Decline, first.await())
        assertTrue(second.await() is ElicitationAnswer.Submit)
    }

    @Test
    fun `an unanswered request times out as denied or cancelled`() = runTest {
        val broker = McpInteractionBroker(answerTimeout = 10.seconds)
        val sampling = async { broker.askSamplingApproval("s", "p", 10) }
        advanceTimeBy(11_000)
        assertEquals(SamplingDecision.DENY, sampling.await())

        val elicitation = async { broker.askElicitation("s", "q", emptyList()) }
        advanceTimeBy(11_000)
        assertEquals(ElicitationAnswer.Cancel, elicitation.await())
    }

    @Test
    fun `a stale answer for an older request is ignored`() = runTest {
        val broker = McpInteractionBroker()
        val pending = async { broker.askSamplingApproval("s", "p", 10) }
        runCurrent()
        val shown = broker.current.value!!

        broker.answerSampling(shown.id + 99, SamplingDecision.ALLOW_ONCE)
        runCurrent()
        assertEquals(shown, broker.current.value)

        broker.answerSampling(shown.id, SamplingDecision.DENY)
        assertEquals(SamplingDecision.DENY, pending.await())
    }

    @Test
    fun `the in-use indicator lasts exactly as long as the block`() = runTest {
        val broker = McpInteractionBroker()
        val seenDuring = broker.whileSampling("weather") { broker.activeSamplingServers.value }

        assertEquals(listOf("weather"), seenDuring)
        assertEquals(emptyList<String>(), broker.activeSamplingServers.value)
    }
}
