package com.mcplocal.app.mcp.interaction

import java.util.concurrent.atomic.AtomicLong
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject

/** Something an MCP server is waiting on the user for. Exactly one is shown at a time. */
sealed interface McpInteraction {
    val id: Long
    val serverName: String

    /** A server asks to run a prompt through the on-device model (F1). */
    data class SamplingApproval(
        override val id: Long,
        override val serverName: String,
        val preview: String,
        val maxOutputTokens: Int,
    ) : McpInteraction

    /** A server asks the user to fill in a short form (F2). */
    data class Elicitation(
        override val id: Long,
        override val serverName: String,
        val message: String,
        val fields: List<ElicitationField>,
    ) : McpInteraction
}

enum class SamplingDecision { ALLOW_ONCE, ALWAYS_ALLOW_SERVER, DENY }

sealed interface ElicitationAnswer {
    data class Submit(val content: JsonObject) : ElicitationAnswer
    data object Decline : ElicitationAnswer
    data object Cancel : ElicitationAnswer
}

/**
 * The single hand-off point between MCP server requests (which arrive on
 * SDK coroutines, at any time, from any server) and the UI (which can show
 * one dialog at a time). App-scoped, so a request is shown whichever tab
 * the user is on.
 *
 * Requests queue on [queue]: the second one waits, invisible, until the
 * first is answered. Each shown request waits at most [answerTimeout] for
 * the user, then resolves as if dismissed (sampling: denied; elicitation:
 * cancelled). If the server gives up first, the SDK cancels the waiting
 * coroutine and the dialog disappears.
 */
class McpInteractionBroker(private val answerTimeout: Duration = DEFAULT_ANSWER_TIMEOUT) {

    private val queue = Mutex()
    private val ids = AtomicLong()

    private val _current = MutableStateFlow<McpInteraction?>(null)

    /** The request to show now, or null. */
    val current: StateFlow<McpInteraction?> = _current.asStateFlow()

    private var pendingAnswer: CompletableDeferred<Any>? = null

    private val _activeSamplingServers = MutableStateFlow<List<String>>(emptyList())

    /** Servers currently running a prompt on the on-device model; drives the "in use" indicator. */
    val activeSamplingServers: StateFlow<List<String>> = _activeSamplingServers.asStateFlow()

    suspend fun askSamplingApproval(serverName: String, preview: String, maxOutputTokens: Int): SamplingDecision =
        ask<SamplingDecision>(onTimeout = SamplingDecision.DENY) { id ->
            McpInteraction.SamplingApproval(id, serverName, preview, maxOutputTokens)
        }

    suspend fun askElicitation(serverName: String, message: String, fields: List<ElicitationField>): ElicitationAnswer =
        // The type argument must be explicit: inferred from `onTimeout` it would be
        // ElicitationAnswer.Cancel, and every real answer would then fail the cast in
        // ask() and silently turn into a cancel.
        ask<ElicitationAnswer>(onTimeout = ElicitationAnswer.Cancel) { id ->
            McpInteraction.Elicitation(id, serverName, message, fields)
        }

    /** Called by the UI. Ignored unless [id] is the request currently shown (a stale tap after a timeout). */
    fun answerSampling(id: Long, decision: SamplingDecision) = answer(id, decision)

    fun answerElicitation(id: Long, answer: ElicitationAnswer) = answer(id, answer)

    /** Marks [serverName] as using the model for the duration of [block]. */
    suspend fun <T> whileSampling(serverName: String, block: suspend () -> T): T {
        _activeSamplingServers.update { it + serverName }
        try {
            return block()
        } finally {
            _activeSamplingServers.update { it - serverName }
        }
    }

    private suspend inline fun <reified T : Any> ask(onTimeout: T, crossinline build: (Long) -> McpInteraction): T =
        queue.withLock {
            val deferred = CompletableDeferred<Any>()
            val interaction = build(ids.incrementAndGet())
            synchronized(this) {
                pendingAnswer = deferred
                _current.value = interaction
            }
            try {
                (withTimeoutOrNull(answerTimeout) { deferred.await() } as? T) ?: onTimeout
            } finally {
                synchronized(this) {
                    pendingAnswer = null
                    _current.value = null
                }
            }
        }

    private fun answer(id: Long, value: Any) {
        synchronized(this) {
            if (_current.value?.id != id) return
            pendingAnswer?.complete(value)
        }
    }

    companion object {
        val DEFAULT_ANSWER_TIMEOUT: Duration = 2.minutes
    }
}
