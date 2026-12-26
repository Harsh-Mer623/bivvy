package com.mcplocal.app.ui.chat

import java.io.IOException
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatLogicTest {

    private fun user(t: String) = ChatMessage.text(ChatMessage.Role.USER, t)
    private fun model(t: String) = ChatMessage.text(ChatMessage.Role.MODEL, t)

    // ── Stop guard (the double-tap-on-Send bug) ─────────────────────────────

    @Test
    fun `stop is ignored right after a turn starts and honoured after the guard`() {
        assertFalse(shouldHonorStop(turnStartedAtMs = 10_000, nowMs = 10_000))
        assertFalse(shouldHonorStop(10_000, 10_000 + STOP_GUARD_MS - 1))
        assertTrue(shouldHonorStop(10_000, 10_000 + STOP_GUARD_MS))
    }

    @Test
    fun `button shows working, never stop, until armed`() {
        assertEquals(ActionButtonMode.WORKING, actionButtonMode(isGenerating = true, stopArmed = false, canSend = false))
        assertEquals(ActionButtonMode.STOP, actionButtonMode(isGenerating = true, stopArmed = true, canSend = true))
        assertEquals(ActionButtonMode.SEND, actionButtonMode(false, false, canSend = true))
        assertEquals(ActionButtonMode.SEND_DISABLED, actionButtonMode(false, false, canSend = false))
    }

    // ── Model history ───────────────────────────────────────────────────────

    @Test
    fun `history alternates, drops a trailing unanswered question and starts with the user`() {
        val history = buildModelHistory(listOf(model("hi"), user("q1"), model("a1"), user("q2")))
        assertEquals(listOf("q1" to true, "a1" to false), history.map { it.text to it.fromUser })
    }

    @Test
    fun `consecutive same-role messages collapse to the latest`() {
        val history = buildModelHistory(listOf(user("a"), user("b"), model("c"), model("d")))
        assertEquals(listOf("b", "d"), history.map { it.text })
    }

    @Test
    fun `history keeps the newest turns that fit the character budget`() {
        val msgs = (1..10).flatMap { listOf(user("question $it"), model("answer $it")) }
        val history = buildModelHistory(msgs, maxTurns = 100, maxChars = 40)
        assertTrue(history.sumOf { it.text.length } <= 40)
        assertEquals("answer 10", history.last().text)
        assertTrue(history.first().fromUser)
    }

    @Test
    fun `screens and blank messages are skipped and long messages capped`() {
        val long = "x".repeat(5000)
        val history = buildModelHistory(listOf(user(long), model("   "), model("ok")), perMessageChars = 100)
        assertEquals(listOf(100, 2), history.map { it.text.length })
    }

    @Test
    fun `char budget scales with context and stays bounded`() {
        assertTrue(historyCharBudget(8192) in 5000..9000)
        assertEquals(1500, historyCharBudget(100))
        assertEquals(24000, historyCharBudget(1_000_000))
    }

    // ── Friendly errors: no raw exception text ──────────────────────────────

    @Test
    fun `cancellation wording never reaches the user`() {
        for (t in listOf(
            IllegalStateException("StandaloneCoroutine was cancelled"),
            RuntimeException("Task cancelled"),
            CancellationException("x"),
        )) {
            val text = friendlyTurnError(t)
            assertFalse(text, "Coroutine" in text || "Task cancelled" in text)
            assertTrue(text.contains("interrupted"))
        }
    }

    @Test
    fun `context overflow and memory failures get actionable text`() {
        val overflow = IllegalStateException("Input token ids are too long. Exceeding the maximum number of tokens allowed: 5176 >= 4096")
        assertTrue(isContextOverflow(overflow))
        assertTrue(friendlyTurnError(overflow).contains("new chat"))
        assertTrue(friendlyTurnError(OutOfMemoryError()).contains("memory"))
    }

    @Test
    fun `unknown errors fall back to a generic sentence without the exception text`() {
        val text = friendlyTurnError(IOException("native crash at 0xDEADBEEF libtflite.so"))
        assertFalse("0xDEADBEEF" in text || "libtflite" in text)
    }

    @Test
    fun `load errors name the model and never leak native text`() {
        val text = friendlyLoadError(IllegalStateException("Model failed to load (x.litertlm, 2400 MB). GPU: OpenCL error 0x3E. CPU: boom"), "Gemma 4 E2B")
        assertTrue(text.startsWith("Gemma 4 E2B"))
        assertFalse("OpenCL" in text || "0x3E" in text)
        assertTrue(friendlyLoadError(OutOfMemoryError(), null).startsWith("The model"))
    }

    // ── Names, gates, permissions ───────────────────────────────────────────

    @Test
    fun `model names are readable`() {
        assertEquals("Gemma 4 E2B", friendlyModelName("gemma-4-E2B-it.litertlm"))
        assertEquals("Model", friendlyModelName(".litertlm"))
        assertEquals("set alarm", friendlyToolName("set_alarm"))
        assertEquals("create issue (github)", friendlyToolName("github__create_issue"))
    }

    @Test
    fun `composer explains why it cannot send`() {
        assertEquals(ComposerGate.Open, composerGate(ChatStateKind.READY, "x"))
        val loading = composerGate(ChatStateKind.LOADING, "Gemma") as ComposerGate.Blocked
        assertTrue(loading.placeholder.contains("Gemma"))
        assertTrue(composerGate(ChatStateKind.NO_MODEL, null) is ComposerGate.Blocked)
        assertTrue(composerGate(ChatStateKind.ERROR, null) is ComposerGate.Blocked)
    }

    @Test
    fun `permissions are requested per tool and per sdk`() {
        assertEquals(listOf("android.permission.POST_NOTIFICATIONS"), requiredPermissionsFor("set_alarm", 34))
        assertEquals(emptyList<String>(), requiredPermissionsFor("notify", 30))
        assertEquals(2, requiredPermissionsFor("add_to_calendar", 34).size)
        assertEquals(emptyList<String>(), requiredPermissionsFor("search", 34))
        assertEquals(emptyList<String>(), requiredPermissionsFor(null, 34))
    }

    @Test
    fun `streaming reveal completes the current word`() {
        assertEquals(5, revealEnd("hello world", 3))
        assertEquals(11, revealEnd("hello world", 99))
        assertEquals(5, revealEnd("hello world", 5))
        assertEquals(16, revealEnd("a".repeat(100), 0, maxExtra = 16))
    }
}
