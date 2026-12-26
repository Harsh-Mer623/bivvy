package com.mcplocal.app.llm

import com.google.ai.edge.litertlm.ToolProvider
import kotlinx.coroutines.flow.Flow

/** One tool call the model requested, in this app's own vocabulary. */
data class EngineToolCall(val name: String, val arguments: Map<String, Any?>)

/**
 * One tool result to feed back into the conversation. [resultJson] is any
 * JSON-serializable value already rendered to text — callers own encoding.
 */
data class EngineToolResult(val name: String, val resultJson: String)

/**
 * One streamed slice of a model turn. [text] is an incremental fragment to
 * append to whatever has already streamed; [toolCalls] is non-empty only on
 * the delta where the model finished emitting a tool call.
 */
data class EngineMessage(val text: String, val toolCalls: List<EngineToolCall> = emptyList())

/** One earlier turn of a sampling request's conversation (see [LlmEngine.runSampling]). */
data class SamplingTurn(val fromUser: Boolean, val text: String)

/**
 * A swappable on-device inference engine.
 *
 * The rest of the app depends only on this interface for message shape, so
 * the underlying runtime (LiteRT-LM today, MediaPipe or llama.cpp later)
 * can change without touching the agent or UI layers. Tool *registration*
 * (the [ToolProvider] list) is the one exception: it is LiteRT-LM's own
 * reflection/OpenAPI tool-description mechanism, and building an
 * app-level abstraction over it has no second backend to justify it today.
 */
interface LlmEngine {

    /** True while a model is loaded and ready to generate. */
    val isLoaded: Boolean

    /** File name (without extension) of the loaded model, or null when none is loaded. */
    val loadedModelName: String?

    /**
     * Loads the model at [modelPath] and starts a conversation with
     * [systemInstruction] and [tools] registered. [maxContextTokens] bounds
     * the total prompt size (system instruction + memories + tool schemas +
     * history) the engine will accept — too low and a conversation with
     * many registered tools (e.g. a large MCP server) fails with a "tokens
     * exceeded" error instead of generating; too high costs RAM. Slow
     * (seconds) — must be called off the main thread. Fails with an
     * exception if the model cannot be loaded.
     */
    suspend fun load(
        modelPath: String,
        systemInstruction: String,
        tools: List<ToolProvider> = emptyList(),
        maxContextTokens: Int = DEFAULT_MAX_CONTEXT_TOKENS,
    )

    /**
     * Streams the model's reply to [userText]. Requires a loaded engine;
     * throws [IllegalStateException] otherwise.
     */
    fun generate(userText: String): Flow<EngineMessage>

    /**
     * Resumes the conversation after the caller has executed the tool
     * calls from the previous turn, feeding [results] back to the model.
     */
    fun continueWithToolResults(results: List<EngineToolResult>): Flow<EngineMessage>

    /**
     * Replaces the system instruction and/or tool registration by
     * recreating the conversation. The model stays loaded; in-flight
     * generation must be finished before calling.
     */
    suspend fun updateConversationConfig(systemInstruction: String, tools: List<ToolProvider>)

    /** Starts a fresh conversation (context reset) with the current instruction/tools. Model stays loaded. */
    suspend fun newConversation()

    /**
     * Replaces the live conversation with a fresh one pre-loaded with [history]
     * (oldest first, alternating user/model). Used after a cancelled generation:
     * LiteRT-LM can leave the cancelled conversation failing every later message
     * with "Task cancelled", so the chat continues on a clean one instead.
     */
    suspend fun resetConversation(history: List<SamplingTurn>)

    /**
     * Runs [prompt] through the model in a throwaway conversation that never
     * touches the live chat conversation — no shared history, no tools, no
     * system instruction. For background callers (e.g. the heartbeat worker)
     * that need a one-off answer without polluting or racing the user's
     * actual conversation. Returns null if no model is loaded, the model
     * produced no usable text, or the model isn't loaded at all.
     */
    suspend fun runIsolatedPrompt(prompt: String): String?

    /**
     * Answers an MCP sampling request (Phase 2, F1): like [runIsolatedPrompt]
     * — a throwaway conversation that never touches the live chat — but with
     * the server's own [systemInstruction], its earlier [history] turns, and
     * output capped at [maxOutputTokens]. Runs to completion even if the
     * caller is cancelled (see the implementation for why). Returns null if
     * no model is loaded or the model produced no text.
     */
    suspend fun runSampling(
        systemInstruction: String,
        history: List<SamplingTurn>,
        prompt: String,
        maxOutputTokens: Int,
    ): String?

    /** Cancels an in-flight generation. Safe to call when nothing is generating. */
    fun cancelGeneration()

    /**
     * True when the model was unloaded by [unloadIfIdle] (memory pressure) and will
     * reload itself on the next [generate]. Always false for engines that never trim.
     */
    val unloadedForMemory: Boolean get() = false

    /**
     * Reloads the model if it was trimmed for memory, then — when [history] is non-empty —
     * continues the live conversation from it (oldest first), exactly like [resetConversation].
     * Call before sending a message after the app has been in the background so the chat
     * does not silently continue with an empty context. Returns whether a model is loaded.
     */
    suspend fun reloadIfNeeded(history: List<SamplingTurn> = emptyList()): Boolean = isLoaded

    /**
     * Unloads the model to free memory, but only if nothing is using it and it has been idle
     * for at least [minIdleMillis]; remembers how to reload it. Returns whether it unloaded.
     */
    fun unloadIfIdle(minIdleMillis: Long = 0): Boolean = false

    /** Releases the model and all native resources. Safe to call repeatedly. */
    fun unload()
}

/**
 * LiteRT-LM defaults to 4096 when unset — too small once a real MCP server's
 * tool schemas are registered (a 33-tool server alone needs ~5200 tokens).
 * Community guidance for on-device mobile inference caps context at 4K-8K
 * to bound RAM use, so 8192 is the safer default rather than going higher.
 */
const val DEFAULT_MAX_CONTEXT_TOKENS = 8192
