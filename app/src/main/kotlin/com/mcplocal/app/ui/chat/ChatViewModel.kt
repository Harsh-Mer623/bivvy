package com.mcplocal.app.ui.chat

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import com.mcplocal.app.llm.SamplingTurn
import kotlinx.coroutines.CancellationException
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.google.ai.edge.litertlm.ToolProvider
import com.google.ai.edge.litertlm.tool
import com.google.gson.Gson
import com.mcplocal.app.McpLocalApp
import com.mcplocal.app.actions.DeviceActions
import com.mcplocal.app.data.ChatHistoryStore
import com.mcplocal.app.data.Memory
import com.mcplocal.app.data.MemoryRepository
import com.mcplocal.app.data.SettingsStore
import com.mcplocal.app.data.SoulStore
import com.mcplocal.app.data.ToolApprovalStore
import com.mcplocal.app.data.resolvedContextTokens
import com.mcplocal.app.llm.EngineMessage
import com.mcplocal.app.llm.EngineToolCall
import com.mcplocal.app.llm.EngineToolResult
import com.mcplocal.app.llm.LlmEngine
import com.mcplocal.app.mcp.McpManager
import com.mcplocal.app.model.ModelManager
import com.mcplocal.app.tools.McpOpenApiToolBridge
import com.mcplocal.app.tools.McpToolBudget
import com.mcplocal.app.tools.ScreenToolSet
import com.mcplocal.app.tools.WebToolSet
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject

/** Which model the header names, and whether it is still being copied onto the phone. */
data class ModelInfo(val name: String? = null, val importing: Boolean = false)

/** Remembers which model file the user last chose, so a restart loads that one, not just the newest. */
interface LastModelStore {
    fun get(): String?
    fun set(path: String)
}

internal class PrefsLastModelStore(context: Context) : LastModelStore {
    private val prefs = context.getSharedPreferences("chat_prefs", Context.MODE_PRIVATE)
    override fun get(): String? = prefs.getString("last_model_path", null)
    override fun set(path: String) { prefs.edit().putString("last_model_path", path).apply() }
}

/**
 * Everything the chat screen renders. Exactly one variant is active at a time;
 * [Ready] carries the conversation and per-turn status.
 */
sealed interface ChatUiState {

    /** No model imported yet — show the import call to action. */
    data object NoModel : ChatUiState

    /** Model file exists but is being loaded into the engine. */
    data object ModelLoading : ChatUiState

    /** The engine failed to load; the user can pick another model file. */
    data class ModelError(val message: String) : ChatUiState

    /**
     * Chat ready. [pendingModelReply] holds the in-progress streamed answer,
     * [turnError] holds a recoverable per-turn failure (engine keeps running),
     * [pendingApproval] holds a tool call awaiting a user decision.
     */
    data class Ready(
        val messages: List<ChatMessage> = emptyList(),
        val isGenerating: Boolean = false,
        val pendingModelReply: String = "",
        val turnError: String? = null,
        val pendingApproval: PendingApproval? = null,
        /** Neutral heads-up (not a failure), e.g. "older messages were left out". */
        val notice: String? = null,
        /** What the model is doing besides writing ("Running set alarm"); null while just thinking/writing. */
        val activity: String? = null,
        /** Friendly name of the loaded model; read by the header (it changes when the user switches models). */
        val modelName: String? = null,
        /** True while the engine conversation is being rebuilt after Stop (a send waits for it). */
        val recovering: Boolean = false,
    ) : ChatUiState
}

/** One tool call awaiting a user decision before it can run. */
data class PendingApproval(val toolName: String, val source: String, val argumentsSummary: String)

/** The three answers a user can give a [PendingApproval] prompt. */
enum class ApprovalDecision { ALLOW_ONCE, ALWAYS_ALLOW, DENY }

/** Whether a tool call may run immediately or must be shown to the user first. Pure — no I/O. */
enum class ToolGateDecision { EXECUTE, ASK }

/** Pure decision function, kept separate from the suspend/UI plumbing so it's trivially testable. */
internal fun decideToolGate(storedAllowed: Boolean?): ToolGateDecision =
    if (storedAllowed == true) ToolGateDecision.EXECUTE else ToolGateDecision.ASK

/**
 * Owns the chat conversation and the lifecycle of the on-device engine.
 *
 * Tool calls go through LiteRT-LM's native tool-calling (`Message.toolCalls`,
 * see [LlmEngine]) rather than hand-parsed text markers, with
 * `automaticToolCalling = false` so every call passes through
 * [executeGated] first — the approval gate. A tool either has a persisted
 * always-allow entry in [toolApprovalStore], or the turn suspends on
 * [askUser] until [resolveApproval] is called from the UI.
 *
 * The conversation persists across app restarts via [historyStore];
 * "New chat" resets context while keeping the model loaded.
 */
class ChatViewModel(
    private val modelManager: ModelManager,
    private val engine: LlmEngine,
    private val soulStore: SoulStore,
    private val memoryRepository: MemoryRepository,
    private val historyStore: ChatHistoryStore,
    private val toolApprovalStore: ToolApprovalStore,
    private val settingsStore: SettingsStore,
    private val mcpManager: McpManager,
    private val deviceActions: DeviceActions,
    private val webToolSet: WebToolSet,
    private val screenToolSet: ScreenToolSet,
    private val builtinTools: List<ToolProvider>,
    private val lastModelStore: LastModelStore? = null,
) : ViewModel() {

    private val gson = Gson()

    private val _uiState = MutableStateFlow<ChatUiState>(ChatUiState.NoModel)
    val uiState: StateFlow<ChatUiState> = _uiState.asStateFlow()

    private val _modelInfo = MutableStateFlow(ModelInfo())

    /** Friendly name of the model being loaded / loaded, for the header and the loading screen. */
    val modelInfo: StateFlow<ModelInfo> = _modelInfo.asStateFlow()

    /** Single source of truth for the conversation; mirrored into [ChatUiState.Ready]. */
    private val chatMessages = MutableStateFlow(historyStore.messages.value)

    /** The conversation even while no model is ready, so history stays readable during a load. */
    val messages: StateFlow<List<ChatMessage>> = chatMessages.asStateFlow()

    private val draftPrefill = Channel<String>(Channel.BUFFERED)

    /** Text the composer should be filled with (after "Edit"). One-shot. */
    val prefillDraft: Flow<String> = draftPrefill.receiveAsFlow()

    /** Latest assembled instruction/tools; applied at load and between turns. */
    private var latestInstruction: String = SoulStore.DEFAULT_SOUL
    private var latestTools: List<ToolProvider> = builtinTools

    /** Set when the instruction or tool list changed while generating; flushed before the next send. */
    private var configDirty = false

    private var generationJob: Job? = null

    /** Resets the engine conversation after a Stop; the next send waits for it. */
    private var recoveryJob: Job? = null

    /**
     * The engine's conversation no longer matches the visible chat (after a failed turn, an edit,
     * an undo…). The next turn rebuilds it from the visible text history before generating.
     */
    @Volatile private var needsReset = false

    /** True from Stop until the next send, so the runtime's "Task cancelled" isn't shown as an error. */
    @Volatile private var stopRequested = false

    /** [SystemClock.elapsedRealtime] when the running turn began; backs [shouldHonorStop]. */
    @Volatile private var turnStartedAt = 0L

    /** Set while a tool call is waiting on [resolveApproval]; null otherwise. */
    private var pendingApprovalSignal: CompletableDeferred<ApprovalDecision>? = null

    /** The conversation as it was before "New chat", so a mis-tap can be undone. */
    private var clearedSnapshot: List<ChatMessage>? = null

    private var loadJob: Job? = null
    private var loadToken = 0
    private var lastModelFile: File? = null

    init {
        viewModelScope.launch {
            combine(soulStore.soul, memoryRepository.memories, mcpManager.states) { soul, allMemories, _ ->
                // mcpManager.states is only the trigger here; the actual tool list comes
                // from availableTools() so the qualifiedName/namespacing logic lives in
                // exactly one place (McpManager), not duplicated here.
                val allMcpTools = mcpManager.availableTools()
                // Only a last-resort safety valve against a pathological server (hundreds
                // of tools) exhausting memory building schemas nobody could fit in context
                // anyway — NOT the real mitigation for the token-overflow bug this project
                // hit. That's handled reactively in send(): a normal-sized server (even
                // the 33-tool one that originally overflowed a 4096 default) is expected
                // to fit well within this count and rely on the context-size fix instead
                // (see LlmEngine.DEFAULT_MAX_CONTEXT_TOKENS) plus retryAfterOverflow
                // if it still doesn't.
                // Servers describe tools for huge cloud models (one weather server: ~46k tokens of
                // schema). Fit what the model sees into a slice of the context window instead.
                val budgetChars = (settingsStore.settings.value.resolvedContextTokens * 0.85).toInt()
                    .coerceIn(3_000, 14_000)
                val selection = McpToolBudget.select(
                    allMcpTools.take(SAFETY_VALVE_MAX_MCP_TOOLS),
                    budgetChars,
                ) { ref -> McpOpenApiToolBridge(ref, mcpManager).describedSize() }
                if (selection.skipped.isNotEmpty()) {
                    Log.w(
                        TAG,
                        "MCP tools: exposing ${selection.chosen.size} of ${allMcpTools.size} " +
                            "(budget $budgetChars chars); skipped ${selection.skipped.joinToString { it.qualifiedName }}",
                    )
                }
                val mcpTools = selection.chosen.map { toolRef -> tool(McpOpenApiToolBridge(toolRef, mcpManager)) }
                buildInstruction(soul, allMemories) to (builtinTools + mcpTools)
            }.collect { (instruction, tools) ->
                latestInstruction = instruction
                latestTools = tools
                // Lazy on purpose: applying immediately on every emission (a memory
                // save, an MCP server reconnect blip) would recreate the native
                // Conversation far more often than necessary. Coalescing into one apply
                // right before the next send() (applyConfigIfDirty) means at most one
                // reset per user turn, whatever changed in between — and the visible
                // history is replayed into the fresh conversation, so nothing is forgotten.
                if (engine.isLoaded) configDirty = true
            }
        }
        // Prefer the model the user last chose; fall back to the newest complete download.
        // (Never a half-downloaded ".part" file, which a plain "newest file" lookup could pick.)
        val remembered = lastModelStore?.get()?.let(::File)?.takeIf { it.isFile && it.extension == "litertlm" }
        (remembered ?: modelManager.downloadedModels().firstOrNull())?.let { loadModel(it) }
    }

    /** Copies the picked file into private storage, then loads it into the engine. */
    fun importModel(uri: Uri) {
        viewModelScope.launch {
            _modelInfo.value = ModelInfo(name = null, importing = true)
            _uiState.value = ChatUiState.ModelLoading
            runCatching { modelManager.importFromUri(uri) }
                .onSuccess { imported ->
                    if (imported.extension.lowercase() != "litertlm") {
                        // Copied a photo or a PDF by mistake: remove it rather than leave 2 GB of junk.
                        modelManager.delete(imported)
                        _modelInfo.value = ModelInfo()
                        _uiState.value = ChatUiState.ModelError(
                            "That file isn't a model. Model files end in .litertlm — pick one of those, or tap Get a model.",
                        )
                    } else {
                        loadModel(imported)
                    }
                }
                .onFailure { t ->
                    Log.w(TAG, "Import failed", t)
                    _modelInfo.value = ModelInfo()
                    _uiState.value = ChatUiState.ModelError(friendlyImportError(t))
                }
        }
    }

    /** Loads [modelFile] into the engine. Public so the Models tab can hand over a freshly downloaded model. */
    fun loadModel(modelFile: File) {
        // Switching models mid-answer: end that answer first, keeping what arrived.
        if (generationJob?.isActive == true) {
            stopRequested = true
            engine.cancelGeneration()
            pendingApprovalSignal?.cancel()
            pendingApprovalSignal = null
            generationJob?.cancel()
            generationJob = null
            commitModelReply()
        }
        val name = friendlyModelName(modelFile.name)
        lastModelFile = modelFile
        _modelInfo.value = ModelInfo(name = name)
        _uiState.value = ChatUiState.ModelLoading
        val token = ++loadToken
        val previous = loadJob
        loadJob = viewModelScope.launch {
            previous?.join() // one native load at a time
            val contextTokens = settingsStore.settings.value.resolvedContextTokens
            // What the model is loaded with. MCP servers connect a few seconds after launch — usually
            // while this (slow) load is still running — so the live lists can differ afterwards.
            val loadedInstruction = latestInstruction
            val loadedTools = latestTools
            runCatching { engine.load(modelFile.absolutePath, loadedInstruction, loadedTools, contextTokens) }
                .onSuccess {
                    if (token != loadToken) return@onSuccess
                    // Clearing this blindly dropped every MCP tool that connected during the load:
                    // the model then never saw them (e.g. Weather) until the app restarted.
                    configDirty = latestTools !== loadedTools || latestInstruction != loadedInstruction
                    needsReset = false
                    // The model has no memory of earlier sessions: replay the visible chat into it.
                    val history = historyForModel()
                    if (history.isNotEmpty()) {
                        runCatching { engine.resetConversation(history) }
                            .onFailure { Log.w(TAG, "Could not restore earlier conversation into the model", it) }
                    }
                    lastModelStore?.set(modelFile.absolutePath)
                    _uiState.value = ChatUiState.Ready(messages = chatMessages.value, modelName = name)
                }
                .onFailure { t ->
                    if (token != loadToken) return@onFailure
                    Log.e(TAG, "Model load failed", t)
                    engine.unload()
                    _uiState.value = ChatUiState.ModelError(friendlyLoadError(t, name))
                }
        }
    }

    /** Tries the last model again after a load failure. */
    fun retryLoad() {
        val file = lastModelFile
            ?: lastModelStore?.get()?.let(::File)?.takeIf { it.isFile }
            ?: modelManager.downloadedModels().firstOrNull()
        if (file != null) loadModel(file)
    }

    /**
     * Clears the conversation (UI + persisted history, fresh engine context; model stays loaded).
     * The cleared chat is kept in memory so [undoNewChat] can bring it back after a mis-tap.
     */
    fun newChat() {
        val before = chatMessages.value
        stopRequested = true
        cancelGenerationInternal()
        clearedSnapshot = before.takeIf { it.isNotEmpty() }
        chatMessages.value = emptyList()
        historyStore.clear()
        needsReset = false
        _uiState.update { current ->
            (current as? ChatUiState.Ready)?.copy(
                messages = emptyList(),
                pendingModelReply = "",
                turnError = null,
                notice = null,
                activity = null,
                isGenerating = false,
                pendingApproval = null,
            ) ?: current
        }
        if (engine.isLoaded) {
            recoveryJob = viewModelScope.launch { engine.newConversation() }
        }
    }

    /** Restores the chat cleared by the last [newChat], if nothing new has been said since. */
    fun undoNewChat() {
        val snapshot = clearedSnapshot ?: return
        clearedSnapshot = null
        if (chatMessages.value.isNotEmpty()) return
        replaceMessages(snapshot)
        needsReset = true // the engine's context is blank; replay the restored chat before the next turn
    }

    /** Stops the in-flight generation and keeps whatever partial answer arrived. */
    fun stopGeneration() {
        if (generationJob?.isActive != true) return
        // A double-tap on Send on a laggy phone must not land on Stop (see shouldHonorStop).
        if (!shouldHonorStop(turnStartedAt, SystemClock.elapsedRealtime())) return
        stopRequested = true
        engine.cancelGeneration()
        pendingApprovalSignal?.cancel()
        pendingApprovalSignal = null
        generationJob?.cancel()
        generationJob = null
        // Commit whatever streamed so far so nothing the user read disappears.
        commitModelReply()
        // A cancelled LiteRT-LM conversation can fail every later message with
        // "Task cancelled" — continue on a fresh one carrying the visible history.
        needsReset = true
        _uiState.update { (it as? ChatUiState.Ready)?.copy(recovering = true) ?: it }
        recoveryJob = viewModelScope.launch {
            // Bounded: if the runtime is slow to let go, say so instead of showing "Resetting…" forever.
            val finished = withTimeoutOrNull(RECOVERY_TIMEOUT_MS) {
                runCatching { engine.resetConversation(historyForModel()) }
                    .onSuccess { needsReset = false }
                    .onFailure { Log.w(TAG, "Could not reset conversation after stop", it) }
            }
            _uiState.update { current ->
                (current as? ChatUiState.Ready)?.copy(
                    recovering = false,
                    turnError = if (finished == null) {
                        "The model is slow to recover after stopping. Wait a moment and try again, or start a new chat."
                    } else {
                        current.turnError
                    },
                ) ?: current
            }
        }
    }

    /** The visible text chat as model history, sized to the context window; see [buildModelHistory]. */
    private fun historyForModel(): List<SamplingTurn> = buildModelHistory(
        chatMessages.value,
        maxTurns = HISTORY_TURN_LIMIT,
        maxChars = historyCharBudget(settingsStore.settings.value.resolvedContextTokens),
        perMessageChars = HISTORY_CHAR_LIMIT,
    )

    /** Called from the UI when the user answers a [PendingApproval] prompt. */
    fun resolveApproval(decision: ApprovalDecision) {
        pendingApprovalSignal?.complete(decision)
    }

    /** A choice-button tap from a rendered screen — just [send], named for the call site's intent. */
    fun sendUserAction(label: String) = send(label)

    fun dismissError() = _uiState.update { (it as? ChatUiState.Ready)?.copy(turnError = null) ?: it }

    fun dismissNotice() = _uiState.update { (it as? ChatUiState.Ready)?.copy(notice = null) ?: it }

    /**
     * Runs the last question again: after an error, or to get a different answer. The previous
     * reply (if any) is replaced, and the model re-reads only the turns before it.
     */
    fun retryLastTurn() {
        val state = _uiState.value as? ChatUiState.Ready ?: return
        if (state.isGenerating) return
        val msgs = chatMessages.value
        val index = msgs.indexOfLast { it.role == ChatMessage.Role.USER && it.content is ChatContent.Text }
        if (index < 0) return
        val text = (msgs[index].content as ChatContent.Text).text
        replaceMessages(msgs.take(index))
        startTurn(text, forceReset = true)
    }

    /** Takes the last question back into the composer for editing; its answer is discarded. */
    fun editLastMessage() {
        val state = _uiState.value as? ChatUiState.Ready ?: return
        if (state.isGenerating) return
        val msgs = chatMessages.value
        val index = msgs.indexOfLast { it.role == ChatMessage.Role.USER && it.content is ChatContent.Text }
        if (index < 0) return
        val text = (msgs[index].content as ChatContent.Text).text
        replaceMessages(msgs.take(index))
        _uiState.update { (it as? ChatUiState.Ready)?.copy(turnError = null, notice = null) ?: it }
        needsReset = true
        draftPrefill.trySend(text)
    }

    /** Sends [userText] to the model and streams the reply into the state. */
    fun send(userText: String) = startTurn(userText.trim(), forceReset = false)

    private fun startTurn(trimmed: String, forceReset: Boolean) {
        val state = _uiState.value
        if (trimmed.isEmpty() || state !is ChatUiState.Ready || state.isGenerating) return

        // Taken before the new message is added: this is what the model must already know.
        val priorHistory = historyForModel()
        clearedSnapshot = null
        appendMessage(ChatMessage.text(ChatMessage.Role.USER, trimmed))
        _uiState.update { current ->
            (current as? ChatUiState.Ready)?.copy(
                isGenerating = true,
                pendingModelReply = "",
                turnError = null,
                notice = null,
                activity = null,
            ) ?: current
        }

        stopRequested = false
        turnStartedAt = SystemClock.elapsedRealtime()
        generationJob = viewModelScope.launch {
            try {
                recoveryJob?.join() // a post-Stop conversation reset must finish first
                if (configDirty) {
                    configDirty = false
                    engine.updateConversationConfig(latestInstruction, latestTools)
                    needsReset = true // that rebuilt an empty conversation: replay the chat into it
                }
                if (needsReset || forceReset) {
                    engine.resetConversation(priorHistory)
                    needsReset = false
                }
                runAgentLoop(engine.generate(trimmed))
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                // Stop was pressed: the runtime reports its own "Task cancelled" — not an error.
                if (stopRequested) return@launch
                Log.w(TAG, "Turn failed", t)
                // A screen tool call may have already succeeded before this turn failed;
                // consume it so a later, unrelated turn can't inherit a stale screen.
                screenToolSet.consumeScreen()
                needsReset = true
                if (isContextOverflow(t) && retryAfterOverflow(trimmed, priorHistory)) {
                    // Recovered — runAgentLoop already published/committed the reply.
                } else {
                    failTurn(friendlyTurnError(t))
                }
            } finally {
                generationJob = null
            }
        }
    }

    /** Ends the turn with an error, keeping any partial answer the user already saw. */
    private fun failTurn(message: String) {
        commitModelReply()
        _uiState.update { current ->
            (current as? ChatUiState.Ready)?.copy(
                isGenerating = false,
                activity = null,
                turnError = message,
            ) ?: current
        }
    }

    /**
     * One-shot recovery from "the prompt no longer fits": first retry with only the latest
     * exchange remembered; if MCP tool schemas are what overflows, also with half of them.
     * The trim only lasts until the next reactive config change recomputes the full tool
     * list — this is a rescue for the current turn, not a permanent setting.
     */
    private suspend fun retryAfterOverflow(userText: String, history: List<SamplingTurn>): Boolean {
        val mcpToolCount = latestTools.size - builtinTools.size
        val shortHistory = history.takeLast(2).dropWhile { !it.fromUser }
        val attempts = buildList {
            add(shortHistory to latestTools)
            if (mcpToolCount > 0) {
                add(emptyList<SamplingTurn>() to (builtinTools + latestTools.drop(builtinTools.size).take(mcpToolCount / 2)))
            }
        }
        for ((index, attempt) in attempts.withIndex()) {
            val (turns, tools) = attempt
            val lastAttempt = index == attempts.lastIndex
            try {
                publishPending("")
                engine.updateConversationConfig(latestInstruction, tools)
                latestTools = tools
                engine.resetConversation(turns)
                runAgentLoop(engine.generate(userText))
                needsReset = true // the model only holds a trimmed memory now; rebuild from the full chat next turn
                _uiState.update { current ->
                    (current as? ChatUiState.Ready)?.copy(
                        notice = "This conversation was getting long, so the model only remembers the latest part. " +
                            "Start a new chat or raise Conversation length in Settings for more.",
                    ) ?: current
                }
                return true
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                if (stopRequested) return true
                Log.w(TAG, "Overflow retry ${index + 1} failed", t)
                screenToolSet.consumeScreen()
                if (lastAttempt) {
                    failTurn(friendlyTurnError(t))
                    return true // handled — don't also report the original error
                }
            }
        }
        return false
    }

    /**
     * Streams turns, gating and executing tool calls, until the model
     * produces a final answer or the round cap is hit.
     */
    private suspend fun runAgentLoop(initialFlow: Flow<EngineMessage>) {
        var flow = initialFlow
        var rounds = 0
        while (true) {
            val (text, toolCalls) = streamTurn(flow)
            if (toolCalls.isEmpty() || rounds >= MAX_TOOL_ROUNDS) {
                publishPending(text)
                val committed = commitModelReply()
                if (!committed) {
                    // Nothing came back (an empty answer): say so, with a way to retry, instead of going silent.
                    _uiState.update { current ->
                        (current as? ChatUiState.Ready)?.copy(
                            turnError = "The model didn't write an answer. Tap Try again, or rephrase your message.",
                        ) ?: current
                    }
                }
                return
            }
            rounds++
            publishPending(text)
            // Sequential, not `.map` — approvals must be asked one at a time (there is a
            // single pendingApprovalSignal), and a suspend lambda can't satisfy List.map's
            // non-suspend transform type anyway.
            val results = mutableListOf<EngineToolResult>()
            for (call in toolCalls) {
                setActivity("Running ${friendlyToolName(call.name)}…")
                results += EngineToolResult(call.name, executeGated(call))
            }
            setActivity(null)
            flow = engine.continueWithToolResults(results)
        }
    }

    private fun setActivity(label: String?) {
        _uiState.update { current -> (current as? ChatUiState.Ready)?.copy(activity = label) ?: current }
    }

    /** Streams one turn, publishing throttled updates. Returns the accumulated text and the last non-empty tool-call list. */
    private suspend fun streamTurn(flow: Flow<EngineMessage>): Pair<String, List<EngineToolCall>> {
        val accumulated = StringBuilder()
        var lastToolCalls = emptyList<EngineToolCall>()
        var lastPublishAt = 0L
        flow.collect { delta ->
            accumulated.append(delta.text)
            if (delta.toolCalls.isNotEmpty()) lastToolCalls = delta.toolCalls
            val now = SystemClock.elapsedRealtime()
            if (now - lastPublishAt >= PUBLISH_INTERVAL_MS) {
                lastPublishAt = now
                publishPending(accumulated.toString())
            }
        }
        return accumulated.toString() to lastToolCalls
    }

    /** Resolves approval (asking the user if needed) and executes [call], returning a JSON result string either way. */
    private suspend fun executeGated(call: EngineToolCall): String {
        val stored = toolApprovalStore.isAllowed(call.name)
        val decision = when (decideToolGate(stored)) {
            ToolGateDecision.EXECUTE -> ApprovalDecision.ALLOW_ONCE
            ToolGateDecision.ASK -> askUser(call)
        }
        if (decision == ApprovalDecision.ALWAYS_ALLOW) toolApprovalStore.setAlwaysAllowed(call.name)
        if (decision == ApprovalDecision.DENY) return """{"status":"denied_by_user"}"""
        Log.i(TAG, "Executing tool ${call.name}")
        // executeMcpTool's network call is already non-blocking suspend (Ktor), safe on
        // any dispatcher. executeBuiltinTool is not: WebToolSet.search/fetchPage use
        // runBlocking internally (see WebToolSet's doc for why), and this whole call
        // chain runs on viewModelScope's Main.immediate dispatcher by default — without
        // this, a web-tool call would freeze the UI for the duration of the HTTP
        // request. IO dispatch moves that blocking wait off the main thread.
        // A tool that throws (bad arguments, missing permission, I/O) must come back to the model as a
        // result it can explain to the user — never abort the whole turn.
        return try {
            if (MCP_TOOL_NAME_DELIMITER in call.name) {
                executeMcpTool(call)
            } else {
                withContext(Dispatchers.IO) { executeBuiltinTool(call) }
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            Log.w(TAG, "Tool ${call.name} failed", t)
            gson.toJson(mapOf("status" to "error", "message" to (t.message ?: t.javaClass.simpleName).take(200)))
        }
    }

    private suspend fun executeMcpTool(call: EngineToolCall): String {
        val arguments = buildJsonObject { call.arguments.forEach { (key, value) -> put(key, value.toJsonElement()) } }
        return mcpManager.callTool(call.name, arguments).getOrElse { "error: ${it.message}" }
    }

    /**
     * Manual dispatch for every compile-time-known tool. LiteRT-LM's `@Tool`
     * reflection is only invoked by the engine's *automatic* tool-calling
     * path (disabled here for the approval gate to work — see
     * [LlmEngine.updateConversationConfig]), so with manual calling this app
     * has to invoke the matching Kotlin function itself. A flat `when` is
     * more maintainable than a second reflection layer on top of
     * LiteRT-LM's own: this is the one place that has to know every
     * built-in tool's name and signature, so it stays greppable.
     */
    private fun executeBuiltinTool(call: EngineToolCall): String {
        val result: Any = when (call.name) {
            "notify" -> deviceActions.notify(call.arg("message"))
            "set_alarm" -> deviceActions.setAlarm(
                listOfNotNull(call.argOrNull("time"), call.argOrNull("label")).joinToString(" | "),
            )
            "set_torch" -> deviceActions.setTorch(call.arg("state"))
            "vibrate" -> deviceActions.vibrate(call.arg("millis"))
            "open_wifi_panel" -> deviceActions.openWifiPanel()
            "add_to_calendar" -> deviceActions.addToCalendar("${call.arg("date_time")} | ${call.arg("title")}")
            "get_device_info" -> deviceActions.getDeviceInfo()
            "save_memory" -> {
                val saved = memoryRepository.add(call.arg("content"), call.argOrNull("category") ?: "fact")
                if (saved) mapOf("status" to "saved") else mapOf("status" to "already_known")
            }
            "search_memories" -> memoryRepository.search(call.arg("query"))
            "delete_memory" -> {
                val removed = memoryRepository.delete(call.arg("content"))
                mapOf("status" to if (removed > 0) "deleted" else "not_found")
            }
            "render_screen" -> screenToolSet.renderScreen(call.arg("spec"))
            "search" -> webToolSet.search(call.arg("query"))
            "fetch_page" -> webToolSet.fetchPage(call.arg("url"))
            else -> mapOf("status" to "unknown_tool", "name" to call.name)
        }
        return gson.toJson(result)
    }

    private suspend fun askUser(call: EngineToolCall): ApprovalDecision {
        val deferred = CompletableDeferred<ApprovalDecision>()
        pendingApprovalSignal = deferred
        _uiState.update { current ->
            (current as? ChatUiState.Ready)?.copy(
                pendingApproval = PendingApproval(
                    toolName = call.name,
                    source = sourceOf(call.name),
                    argumentsSummary = call.arguments.entries.joinToString { "${it.key}=${it.value}" },
                ),
            ) ?: current
        }
        val decision = deferred.await()
        _uiState.update { current -> (current as? ChatUiState.Ready)?.copy(pendingApproval = null) ?: current }
        pendingApprovalSignal = null
        return decision
    }

    private fun sourceOf(toolName: String): String =
        if (MCP_TOOL_NAME_DELIMITER in toolName) toolName.substringBefore(MCP_TOOL_NAME_DELIMITER) else "Built-in"

    private fun appendMessage(message: ChatMessage) = replaceMessages(chatMessages.value + message)

    /** Swaps the whole conversation (append, retry/edit truncation, undo) and persists it. */
    private fun replaceMessages(updated: List<ChatMessage>) {
        val capped = if (updated.size > ChatHistoryStore.MAX_MESSAGES) updated.takeLast(ChatHistoryStore.MAX_MESSAGES) else updated
        chatMessages.value = capped
        historyStore.replaceAll(capped)
        _uiState.update { current ->
            (current as? ChatUiState.Ready)?.copy(messages = capped) ?: current
        }
    }

    private fun publishPending(text: String) {
        _uiState.update { current ->
            (current as? ChatUiState.Ready)?.copy(pendingModelReply = text) ?: current
        }
    }

    /**
     * Appends the turn's result as a message: a rendered screen if the model produced one, else plain text.
     * Returns false when there was nothing to show (an empty reply).
     */
    private fun commitModelReply(): Boolean {
        val reply = (_uiState.value as? ChatUiState.Ready)?.pendingModelReply ?: ""
        _uiState.update { current ->
            (current as? ChatUiState.Ready)?.copy(
                pendingModelReply = "",
                isGenerating = false,
                activity = null,
            ) ?: current
        }
        val screen = screenToolSet.lastRenderedScreen.value
        if (screen != null) {
            appendMessage(ChatMessage(ChatMessage.Role.MODEL, ChatContent.ScreenContent(screen)))
            screenToolSet.consumeScreen()
            return true
        }
        if (reply.isNotBlank()) {
            appendMessage(ChatMessage.text(ChatMessage.Role.MODEL, reply))
            return true
        }
        return false
    }

    private fun buildInstruction(soul: String, allMemories: List<Memory>): String {
        val promoted = allMemories.filter { it.hitCount >= MemoryRepository.PROMOTION_HITS }
        val recent = allMemories.minus(promoted.toSet())
        val injected = (promoted + recent).take(MAX_INJECTED_MEMORIES)
        return buildString {
            append(soul)
            if (injected.isNotEmpty()) {
                append("\n\nWhat you know about the user (treat as true):\n")
                injected.forEach {
                    val marker = if (it.hitCount >= MemoryRepository.PROMOTION_HITS) "(core) " else ""
                    append("- ").append(marker).append(it.content).append('\n')
                }
            }
        }
    }

    private fun cancelGenerationInternal() {
        engine.cancelGeneration()
        generationJob?.cancel()
        generationJob = null
    }

    override fun onCleared() {
        engine.unload()
        super.onCleared()
    }

    companion object {
        private val TAG = ChatViewModel::class.java.simpleName

        /** Replay limits for [historyForModel] (the char budget also scales with the context window). */
        private const val HISTORY_TURN_LIMIT = 16
        private const val HISTORY_CHAR_LIMIT = 1500

        /** UI republish rate for streaming text (~8 fps is beyond perception smoothness). */
        private const val PUBLISH_INTERVAL_MS = 120L

        /** Longest the UI shows "Resetting…" after Stop before reporting a problem. */
        private const val RECOVERY_TIMEOUT_MS = 20_000L

        /** Upper bound so a large memory store can never blow the context window. */
        private const val MAX_INJECTED_MEMORIES = 25

        /** Safety bound so a tool-calling loop can never run away (matches the architecture doc's stated max). */
        private const val MAX_TOOL_ROUNDS = 8

        /** Matches [McpManager]'s own namespacing convention (`server__tool`). */
        private const val MCP_TOOL_NAME_DELIMITER = "__"

        /** Last-resort cap — see the comment where it's used in the init block. */
        private const val SAFETY_VALVE_MAX_MCP_TOOLS = 150

        /** Factory wiring the ViewModel to the app-scoped dependency graph. */
        val Factory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val app = McpLocalApp.instance
                    ?: error("ChatViewModel created before Application initialized")
                return ChatViewModel(
                    modelManager = app.modelManager,
                    engine = app.engine,
                    soulStore = app.soulStore,
                    memoryRepository = app.memoryRepository,
                    historyStore = ChatHistoryStore(app),
                    toolApprovalStore = app.toolApprovalStore,
                    settingsStore = app.settingsStore,
                    mcpManager = app.mcpManager,
                    deviceActions = app.deviceActions,
                    webToolSet = app.webToolSet,
                    screenToolSet = app.screenToolSet,
                    builtinTools = app.builtinToolProviders,
                    lastModelStore = PrefsLastModelStore(app),
                ) as T
            }
        }
    }
}

private fun EngineToolCall.arg(key: String): String =
    arguments[key]?.toString() ?: error("Tool call '$name' is missing required argument '$key'")

private fun EngineToolCall.argOrNull(key: String): String? = arguments[key]?.toString()

/** Converts an [EngineToolCall] argument value into a proper JSON element instead of a stringified guess. */
private fun Any?.toJsonElement(): JsonElement = when (this) {
    null -> JsonNull
    is JsonElement -> this
    is String -> JsonPrimitive(this)
    is Boolean -> JsonPrimitive(this)
    is Number -> JsonPrimitive(this)
    is Map<*, *> -> buildJsonObject { entries.forEach { (key, value) -> put(key.toString(), value.toJsonElement()) } }
    is List<*> -> buildJsonArray { forEach { add(it.toJsonElement()) } }
    else -> JsonPrimitive(toString())
}
