package com.mcplocal.app.llm

import android.util.Log
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.Message
import com.google.ai.edge.litertlm.ToolProvider
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * [LlmEngine] backed by Google's LiteRT-LM runtime (Gemma and other .litertlm models).
 *
 * [lifecycleMutex] serializes every operation that touches the native
 * [Engine]/[Conversation] handles — not just load/unload, but also
 * [generate], [continueWithToolResults], and [runIsolatedPrompt]. That last
 * part matters: without it, a background caller (the heartbeat worker) and
 * the live chat screen could both call `sendMessageAsync` on native handles
 * at the same time. Whether or not the native runtime would survive that,
 * running two inferences at once on one phone's GPU/CPU is wasteful even if
 * it "worked," so everything is serialized through this one lock regardless.
 *
 * [unload] and [unloadIfIdle] take the same mutex (try-lock, never blocking the
 * caller): if a generation holds it, the in-flight turn is cancelled and the
 * unload is finished by a background job as soon as the lock frees, so the
 * native handles are never closed underneath a running `sendMessageAsync`.
 * [cancelGeneration] only calls the native `cancelProcess`, which is safe to
 * run concurrently with streaming.
 *
 * **Memory trimming.** [unloadIfIdle] (called from the Application's
 * `onTrimMemory`) closes the model but remembers how it was loaded
 * ([lastLoad]); the next [generate]/[continueWithToolResults]/[reloadIfNeeded]
 * reloads it lazily, so a trimmed model costs the user one ~15 s load instead
 * of the whole process being killed.
 */
class LiteRtLmEngine(private val cacheDir: File) : LlmEngine {

    private val lifecycleMutex = Mutex()

    @Volatile
    private var engine: Engine? = null

    @Volatile
    private var conversation: Conversation? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Bumped by every load; lets a deferred unload notice that a newer load superseded it. */
    private val loadEpoch = AtomicLong()

    /** Set while an unload waits for a running generation to finish; reads as "not loaded". */
    @Volatile
    private var unloadPending = false

    /** Parameters of the last successful [load], kept so a memory-trimmed model can be reloaded lazily. */
    private data class LoadRequest(
        val modelPath: String,
        val maxContextTokens: Int,
    )

    @Volatile
    private var lastLoad: LoadRequest? = null

    @Volatile
    private var trimmedForMemory = false

    @Volatile
    private var lastUsedAt = 0L

    /**
     * Plain-text mirror of the live conversation (completed turns only), kept so a model that was
     * trimmed for memory comes back with the same context instead of an empty chat. Guarded by
     * [lifecycleMutex]. Tool-call internals are not mirrored — same as the app's own history replay.
     */
    private val shadowHistory = ArrayList<SamplingTurn>()
    private var pendingUserText: String? = null
    private val pendingReply = StringBuilder()

    /** Remembered so newConversation()/updateConversationConfig() can rebuild consistently. */
    private var currentInstruction: String = ""
    private var currentTools: List<ToolProvider> = emptyList()

    override val isLoaded: Boolean
        get() = engine != null && !unloadPending

    override val unloadedForMemory: Boolean
        get() = trimmedForMemory && engine == null

    @Volatile
    private var loadedModelPath: String? = null

    override val loadedModelName: String?
        get() = loadedModelPath?.let { File(it).nameWithoutExtension }

    override suspend fun load(
        modelPath: String,
        systemInstruction: String,
        tools: List<ToolProvider>,
        maxContextTokens: Int,
    ): Unit = lifecycleMutex.withLock {
        withContext(Dispatchers.IO) {
            loadLocked(modelPath, systemInstruction, tools, maxContextTokens)
        }
    }

    /** Caller must hold [lifecycleMutex]. GPU first, one retry on a cleared cache, then CPU. */
    private fun loadLocked(
        modelPath: String,
        systemInstruction: String,
        tools: List<ToolProvider>,
        maxContextTokens: Int,
    ) {
        loadEpoch.incrementAndGet()
        unloadPending = false
        unloadLocked()
        trimmedForMemory = false
        if (lastLoad?.modelPath != modelPath) shadowHistory.clear()
        pendingUserText = null
        EngineCache.removeOrphans(cacheDir, File(modelPath).parentFile)
        try {
            startEngine(modelPath, Backend.GPU(), systemInstruction, tools, maxContextTokens)
        } catch (gpuFailure: Throwable) {
            unloadLocked()
            // A truncated/stale GPU program cache (e.g. after a driver update or a kill during
            // the first compile) can make an otherwise-working GPU fail to initialise. The cache
            // is only an optimisation, so clear it and try the GPU once more before giving up on it.
            val clearedCache = EngineCache.clear(cacheDir) > 0
            val gpuRetryFailure = if (clearedCache) {
                try {
                    startEngine(modelPath, Backend.GPU(), systemInstruction, tools, maxContextTokens)
                    null
                } catch (t: Throwable) {
                    unloadLocked()
                    t
                }
            } else {
                gpuFailure
            }
            if (gpuRetryFailure != null) {
                // Emulators and devices without OpenCL drivers cannot use the GPU
                // delegate; CPU always works, just slower.
                try {
                    startEngine(modelPath, Backend.CPU(), systemInstruction, tools, maxContextTokens)
                } catch (cpuFailure: Throwable) {
                    cpuFailure.addSuppressed(gpuFailure)
                    val file = File(modelPath)
                    Log.e(TAG, "GPU load failed", gpuFailure)
                    Log.e(TAG, "CPU load failed", cpuFailure)
                    throw IllegalStateException(
                        "Model failed to load (${file.name}, ${file.length() / 1_000_000} MB). " +
                            "GPU: ${gpuFailure.message}. CPU: ${cpuFailure.message}",
                        cpuFailure,
                    )
                }
            }
        }
        lastLoad = LoadRequest(modelPath, maxContextTokens)
    }

    /** Maps native deltas and mirrors completed turns into [shadowHistory]. Runs under [lifecycleMutex]. */
    private fun trackReply(native: Flow<Message>): Flow<EngineMessage> = flow {
        var sawToolCall = false
        native.collect { message ->
            val delta = message.toEngineMessage()
            pendingReply.append(delta.text)
            if (delta.toolCalls.isNotEmpty()) sawToolCall = true
            emit(delta)
        }
        // Reached only when the stream completed without error/cancellation.
        val user = pendingUserText
        if (!sawToolCall && user != null) {
            val reply = pendingReply.toString().trim()
            if (reply.isNotEmpty()) {
                shadowHistory += SamplingTurn(fromUser = true, text = user.take(SHADOW_TURN_CHARS))
                shadowHistory += SamplingTurn(fromUser = false, text = reply.take(SHADOW_TURN_CHARS))
                while (shadowHistory.size > SHADOW_MAX_TURNS) shadowHistory.removeAt(0)
            }
            pendingUserText = null
            pendingReply.setLength(0)
        }
    }

    /** If the model was trimmed for memory, loads it again. Caller must hold [lifecycleMutex]. */
    private fun reloadTrimmedLocked() {
        val request = lastLoad
        if (engine == null && trimmedForMemory && request != null) {
            Log.i(TAG, "Reloading model that was unloaded under memory pressure")
            loadLocked(request.modelPath, currentInstruction, currentTools, request.maxContextTokens)
            if (shadowHistory.isNotEmpty()) rebuildConversationLocked(shadowHistory.toList())
        }
    }

    override suspend fun reloadIfNeeded(history: List<SamplingTurn>): Boolean = lifecycleMutex.withLock {
        if (engine == null && trimmedForMemory) {
            if (history.isNotEmpty()) {
                shadowHistory.clear()
                shadowHistory.addAll(history.takeLast(SHADOW_MAX_TURNS))
            }
            withContext(Dispatchers.IO) { reloadTrimmedLocked() }
        }
        isLoaded
    }

    override fun generate(userText: String): Flow<EngineMessage> = flow {
        lifecycleMutex.withLock {
            if (engine == null) withContext(Dispatchers.IO) { reloadTrimmedLocked() }
            val activeConversation = conversation
                ?: throw IllegalStateException("Cannot generate before load() succeeds")
            lastUsedAt = System.currentTimeMillis()
            pendingUserText = userText
            pendingReply.setLength(0)
            try {
                emitAll(trackReply(activeConversation.sendMessageAsync(userText)))
            } finally {
                lastUsedAt = System.currentTimeMillis()
            }
        }
    }

    override fun continueWithToolResults(results: List<EngineToolResult>): Flow<EngineMessage> = flow {
        lifecycleMutex.withLock {
            if (engine == null) withContext(Dispatchers.IO) { reloadTrimmedLocked() }
            val activeConversation = conversation
                ?: throw IllegalStateException("Cannot continue before load() succeeds")
            val toolResponses = results.map { Content.ToolResponse(it.name, it.resultJson) }
            val toolMessage = Message.tool(Contents.of(toolResponses))
            lastUsedAt = System.currentTimeMillis()
            try {
                emitAll(trackReply(activeConversation.sendMessageAsync(toolMessage)))
            } finally {
                lastUsedAt = System.currentTimeMillis()
            }
        }
    }

    override suspend fun runIsolatedPrompt(prompt: String): String? {
        // Background callers (the heartbeat) must never queue behind — or compete with — the
        // user's live chat for the GPU: if anything else is using the engine, skip this round.
        if (!lifecycleMutex.tryLock()) return null
        try {
            val activeEngine = engine ?: return null
            // NonCancellable for the same reason as runSampling: cancelling a native generation
            // mid-flight (WorkManager stopping the worker) can wedge the runtime for minutes.
            return withContext(Dispatchers.IO + NonCancellable) {
                // A throwaway Conversation from the same Engine: shares the already-loaded
                // model weights (no second copy in RAM) but has its own KV-cache/history,
                // so it can never see or pollute the live chat conversation.
                val isolated = activeEngine.createConversation(
                    ConversationConfig(
                        systemInstruction = Contents.of(""),
                        tools = emptyList(),
                        automaticToolCalling = false,
                        maxOutputToken = ISOLATED_MAX_OUTPUT_TOKENS,
                    ),
                )
                try {
                    val accumulated = StringBuilder()
                    isolated.sendMessageAsync(prompt).collect { accumulated.append(it.toEngineMessage().text) }
                    accumulated.toString().trim().ifBlank { null }
                } finally {
                    isolated.close()
                }
            }
        } finally {
            lifecycleMutex.unlock()
        }
    }

    override suspend fun runSampling(
        systemInstruction: String,
        history: List<SamplingTurn>,
        prompt: String,
        maxOutputTokens: Int,
    ): String? = lifecycleMutex.withLock {
        val activeEngine = engine ?: return@withLock null
        // NonCancellable on purpose. Cancelling a LiteRT-LM generation part-way can
        // leave the runtime unable to start a new session for up to 10 minutes
        // (LiteRT-LM issue #2422, open at the time of writing) — which would break
        // the user's own chat. So if the server stops waiting, the generation still
        // finishes and its answer is simply dropped. maxOutputTokens bounds how long
        // that can take.
        withContext(Dispatchers.IO + NonCancellable) {
            val isolated = activeEngine.createConversation(
                ConversationConfig(
                    systemInstruction = Contents.of(systemInstruction),
                    initialMessages = history.map { turn ->
                        if (turn.fromUser) Message.user(turn.text) else Message.model(turn.text)
                    },
                    tools = emptyList(),
                    automaticToolCalling = false,
                    maxOutputToken = maxOutputTokens,
                ),
            )
            try {
                val accumulated = StringBuilder()
                isolated.sendMessageAsync(prompt).collect { accumulated.append(it.toEngineMessage().text) }
                accumulated.toString().trim().ifBlank { null }
            } finally {
                isolated.close()
            }
        }
    }

    override suspend fun updateConversationConfig(
        systemInstruction: String,
        tools: List<ToolProvider>,
    ): Unit = lifecycleMutex.withLock {
        // Remembered even while trimmed, so a lazy reload uses the newest instruction/tools.
        currentInstruction = systemInstruction
        currentTools = tools
        shadowHistory.clear()
        val activeEngine = engine ?: return
        withContext(Dispatchers.IO) {
            runCatching { conversation?.close() }
            conversation = createConversation(activeEngine, systemInstruction, tools)
        }
    }

    override suspend fun newConversation(): Unit = lifecycleMutex.withLock {
        shadowHistory.clear()
        val activeEngine = engine ?: return
        withContext(Dispatchers.IO) {
            runCatching { conversation?.close() }
            conversation = createConversation(activeEngine, currentInstruction, currentTools)
        }
    }

    override suspend fun resetConversation(history: List<SamplingTurn>): Unit = lifecycleMutex.withLock {
        shadowHistory.clear()
        shadowHistory.addAll(history.takeLast(SHADOW_MAX_TURNS))
        withContext(Dispatchers.IO) {
            if (engine == null) reloadTrimmedLocked() // rebuilds from the history just stored
            else rebuildConversationLocked(history)
        }
    }

    /** Caller must hold [lifecycleMutex] and have a loaded engine. */
    private fun rebuildConversationLocked(history: List<SamplingTurn>) {
        val activeEngine = engine ?: return
        runCatching { conversation?.close() }
        conversation = activeEngine.createConversation(
            ConversationConfig(
                systemInstruction = Contents.of(currentInstruction),
                initialMessages = history.map { turn ->
                    if (turn.fromUser) Message.user(turn.text) else Message.model(turn.text)
                },
                tools = currentTools,
                automaticToolCalling = false,
            ),
        )
    }

    override fun cancelGeneration() {
        // cancelProcess is native and safe to call concurrently with streaming;
        // the active flow terminates via its onError/onDone callback. Deliberately
        // NOT lifecycleMutex-guarded so it can actually interrupt a generate() call
        // that's holding that lock.
        runCatching { conversation?.cancelProcess() }
    }

    override fun unload() {
        trimmedForMemory = false
        lastLoad = null
        unloadWhenFree()
    }

    override fun unloadIfIdle(minIdleMillis: Long): Boolean {
        if (engine == null) return false
        if (System.currentTimeMillis() - lastUsedAt < minIdleMillis) return false
        // Only when nobody is using the engine: a trim must never abort a turn.
        if (!lifecycleMutex.tryLock()) return false
        try {
            if (engine == null) return false
            trimmedForMemory = lastLoad != null
            unloadLocked()
            Log.i(TAG, "Model unloaded under memory pressure; will reload on next use")
            return true
        } finally {
            lifecycleMutex.unlock()
        }
    }

    /**
     * Unloads now if the engine is idle, otherwise cancels the running generation and
     * finishes the unload in the background once the lock frees — unless a newer
     * [load] has happened in the meantime.
     */
    private fun unloadWhenFree() {
        if (lifecycleMutex.tryLock()) {
            try {
                unloadLocked()
            } finally {
                lifecycleMutex.unlock()
            }
            return
        }
        val epoch = loadEpoch.get()
        unloadPending = true
        cancelGeneration()
        scope.launch {
            lifecycleMutex.withLock {
                if (loadEpoch.get() == epoch) unloadLocked()
                unloadPending = false
            }
        }
    }

    private fun startEngine(
        modelPath: String,
        backend: Backend,
        systemInstruction: String,
        tools: List<ToolProvider>,
        maxContextTokens: Int,
    ) {
        val newEngine = Engine(
            EngineConfig(
                modelPath = modelPath,
                backend = backend,
                cacheDir = cacheDir.path,
                maxNumTokens = maxContextTokens,
            ),
        )
        try {
            // Slow: can take up to ~10s for larger models.
            newEngine.initialize()
        } catch (t: Throwable) {
            // close() itself throws "Engine is not initialized" on a half-built engine,
            // which would mask the real failure — swallow it.
            runCatching { newEngine.close() }
            throw IllegalStateException("Model failed to initialize on $backend: ${t.message}", t)
        }
        currentInstruction = systemInstruction
        currentTools = tools
        engine = newEngine
        loadedModelPath = modelPath
        conversation = createConversation(newEngine, systemInstruction, tools)
        Log.i(TAG, "Model loaded on $backend with ${tools.size} tool provider(s)")
    }

    private fun createConversation(
        activeEngine: Engine,
        systemInstruction: String,
        tools: List<ToolProvider>,
    ): Conversation = activeEngine.createConversation(
        ConversationConfig(
            systemInstruction = Contents.of(systemInstruction),
            tools = tools,
            // Manual tool calling is the whole point: it's the only hook the
            // approval gate has — see ChatViewModel's agent loop.
            automaticToolCalling = false,
        ),
    )

    /** Caller must hold [lifecycleMutex]. Never throws: a failing native close must not wedge the state. */
    private fun unloadLocked() {
        val oldConversation = conversation
        val oldEngine = engine
        conversation = null
        engine = null
        loadedModelPath = null
        runCatching { oldConversation?.close() }
        runCatching { oldEngine?.close() }
    }

    private companion object {
        const val TAG = "McpLocalEngine"

        /** The heartbeat asks for "one short sentence"; this bounds a rambling answer. */
        const val ISOLATED_MAX_OUTPUT_TOKENS = 96
        const val SHADOW_MAX_TURNS = 40
        const val SHADOW_TURN_CHARS = 2_000
    }
}

/**
 * LiteRT-LM's GPU backend writes compiled-program / weight caches (`<model>_<hash>_mldrift_*.bin`)
 * into the app cache dir. They are bounded per model, but a model the user later deletes would
 * leave its caches behind forever (the OS only clears cacheDir under storage pressure).
 */
internal object EngineCache {

    private val CACHE_FILE = Regex("""(.+\.litertlm)_.*\.bin""")

    /** Deletes cache files whose model no longer exists in [modelsDir]. Returns the number removed. */
    fun removeOrphans(cacheDir: File, modelsDir: File?): Int {
        if (modelsDir == null) return 0
        var removed = 0
        cacheDir.listFiles()?.forEach { file ->
            val modelName = CACHE_FILE.matchEntire(file.name)?.groupValues?.get(1) ?: return@forEach
            if (file.isFile && !File(modelsDir, modelName).exists() && file.delete()) removed++
        }
        return removed
    }

    /** Deletes every engine cache file. Returns the number removed. */
    fun clear(cacheDir: File): Int {
        var removed = 0
        cacheDir.listFiles()?.forEach { file ->
            if (file.isFile && CACHE_FILE.matches(file.name) && file.delete()) removed++
        }
        return removed
    }
}

/**
 * Maps a native [Message] delta to this app's [EngineMessage]. Pulled out as
 * a top-level function so it's testable without a loaded native engine.
 */
internal fun Message.toEngineMessage(): EngineMessage {
    val text = contents.contents
        .filterIsInstance<Content.Text>()
        .joinToString(separator = "") { it.text }
    val calls = toolCalls.map { EngineToolCall(it.name, it.arguments) }
    return EngineMessage(text, calls)
}
