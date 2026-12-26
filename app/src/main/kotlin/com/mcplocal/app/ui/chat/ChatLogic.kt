package com.mcplocal.app.ui.chat

import com.mcplocal.app.llm.SamplingTurn
import kotlinx.coroutines.CancellationException

/*
 * Pure chat logic: no Android, no coroutines machinery, so it is unit-tested directly
 * (ChatLogicTest). ChatViewModel and ChatScreen only wire these into state and UI.
 */

/** How long after a turn starts that Stop is ignored (and the Send→Stop swap withheld). */
internal const val STOP_GUARD_MS = 600L

/**
 * A lagging phone can deliver a double/triple tap on Send in one burst: the first tap sends,
 * the next ones would land on the Stop button that just replaced it. Stop therefore only counts
 * once the turn has been running for [STOP_GUARD_MS]; the UI also withholds the Stop affordance
 * for the same window, so this is the belt to that pair of braces.
 */
internal fun shouldHonorStop(turnStartedAtMs: Long, nowMs: Long): Boolean =
    turnStartedAtMs <= 0L || nowMs - turnStartedAtMs >= STOP_GUARD_MS

/** What the composer's trailing button should do right now. */
internal enum class ActionButtonMode { SEND, SEND_DISABLED, WORKING, STOP }

internal fun actionButtonMode(
    isGenerating: Boolean,
    stopArmed: Boolean,
    canSend: Boolean,
): ActionButtonMode = when {
    isGenerating && stopArmed -> ActionButtonMode.STOP
    isGenerating -> ActionButtonMode.WORKING
    canSend -> ActionButtonMode.SEND
    else -> ActionButtonMode.SEND_DISABLED
}

/**
 * Model-facing replay of the visible chat: alternating user/model text turns, newest last.
 *
 * Walks backwards from the newest message, keeping whole turns while they fit [maxChars]
 * (each message first capped at [perMessageChars]) and [maxTurns]. Screens and blank
 * messages are skipped; consecutive same-role messages collapse to the later one (the model
 * API needs strict alternation); a trailing user message with no reply is dropped (a model
 * turn must follow it); the result always starts with a user turn.
 */
internal fun buildModelHistory(
    messages: List<ChatMessage>,
    maxTurns: Int = 12,
    maxChars: Int = 7000,
    perMessageChars: Int = 1500,
): List<SamplingTurn> {
    val turns = ArrayList<SamplingTurn>()
    for (m in messages) {
        val text = (m.content as? ChatContent.Text)?.text?.trim() ?: continue
        if (text.isEmpty()) continue
        val fromUser = m.role == ChatMessage.Role.USER
        if (turns.isNotEmpty() && turns.last().fromUser == fromUser) turns.removeAt(turns.lastIndex)
        turns += SamplingTurn(fromUser, text.take(perMessageChars))
    }
    if (turns.lastOrNull()?.fromUser == true) turns.removeAt(turns.lastIndex)

    val kept = ArrayDeque<SamplingTurn>()
    var used = 0
    for (turn in turns.asReversed()) {
        if (kept.size >= maxTurns || used + turn.text.length > maxChars) break
        kept.addFirst(turn)
        used += turn.text.length
    }
    while (kept.isNotEmpty() && !kept.first().fromUser) kept.removeFirst()
    return kept.toList()
}

/** Characters of past conversation to replay for a context window of [contextTokens] (~25%, ~3.5 chars/token). */
internal fun historyCharBudget(contextTokens: Int): Int = (contextTokens * 0.85).toInt().coerceIn(1500, 24000)

/** True for the runtime's "prompt too long" failure. */
internal fun isContextOverflow(t: Throwable): Boolean {
    val message = t.message?.lowercase() ?: return false
    return "token" in message && ("too long" in message || "exceeding" in message || "exceed" in message)
}

private fun Throwable.fullMessage(): String =
    generateSequence(this) { it.cause?.takeIf { c -> c !== it } }.take(4).joinToString(" | ") {
        "${it.javaClass.simpleName} ${it.message.orEmpty()}"
    }.lowercase()

/**
 * Plain-language text for a failed turn. Raw exception text ("StandaloneCoroutine was cancelled",
 * native stack fragments, "Task cancelled") never reaches the screen; it goes to logcat instead.
 */
internal fun friendlyTurnError(t: Throwable): String {
    val m = t.fullMessage()
    return when {
        t is CancellationException || "cancel" in m || "standalonecoroutine" in m ->
            "That answer was interrupted. Tap Try again."
        t is OutOfMemoryError || "out of memory" in m || "oom" in m.split(' ', '|', ':') || "alloc" in m ->
            "The phone ran out of memory while answering. Close other apps, or choose a smaller model in Models."
        isContextOverflow(t) ->
            "This conversation got too long for the model. Start a new chat, or raise Conversation length in Settings."
        "before load" in m || "not loaded" in m || "isn't ready" in m ->
            "The model isn't ready yet. Wait for it to finish loading, then try again."
        "unknownhost" in m || "timeout" in m || "timed out" in m || "connect" in m || "socket" in m ->
            "A connection failed while answering. Check your internet and try again."
        else -> "Something went wrong while answering. Tap Try again, or start a new chat if it keeps happening."
    }
}

/** Plain-language text for a model that failed to load. [modelName] is the friendly name, if known. */
internal fun friendlyLoadError(t: Throwable, modelName: String?): String {
    val m = t.fullMessage()
    val name = modelName ?: "The model"
    return when {
        t is OutOfMemoryError || "out of memory" in m || "alloc" in m || "mmap" in m || "memory" in m ->
            "$name needs more memory than this phone has free. Close other apps and try again, or choose a smaller model."
        "no such file" in m || "enoent" in m || "not found" in m || "corrupt" in m || "invalid" in m ||
            "magic" in m || "parse" in m || "deserial" in m || "flatbuffer" in m ->
            "$name looks damaged or isn't compatible with this app. Delete it in Models and download it again."
        else -> "$name couldn't start on this phone. Try again, or choose a different model."
    }
}

internal fun friendlyImportError(t: Throwable): String = when {
    "enospc" in t.fullMessage() || "space" in t.fullMessage() ->
        "There isn't enough free storage to copy that file. Free some space and try again."
    else -> "Couldn't copy that file onto the phone. Check that it still exists and try again."
}

/** Same human name the Models tab shows ("Gemma 4 E2B"), so a model is called one thing everywhere. */
internal fun friendlyModelName(fileName: String): String =
    com.mcplocal.app.model.humanModelName(fileName.substringAfterLast('/')).ifBlank { "Model" }

/** "set_alarm" → "set alarm"; MCP "server__tool" → "tool (server)". */
internal fun friendlyToolName(name: String): String {
    if ("__" in name) {
        val server = name.substringBefore("__")
        val tool = name.substringAfter("__").replace('_', ' ')
        return "$tool ($server)"
    }
    return name.replace('_', ' ')
}

/** Everything the composer needs to explain itself when it can't send. */
internal sealed interface ComposerGate {
    data object Open : ComposerGate
    data class Blocked(val placeholder: String, val hint: String) : ComposerGate
}

internal fun composerGate(kind: ChatStateKind, modelName: String?): ComposerGate = when (kind) {
    ChatStateKind.READY -> ComposerGate.Open
    ChatStateKind.LOADING -> ComposerGate.Blocked(
        placeholder = "Loading ${modelName ?: "the model"}…",
        hint = "Still loading ${modelName ?: "the model"} — you can type now and send in a moment.",
    )
    ChatStateKind.NO_MODEL -> ComposerGate.Blocked(
        placeholder = "Get a model to start chatting",
        hint = "There's no model on this phone yet. Tap Get a model first.",
    )
    ChatStateKind.ERROR -> ComposerGate.Blocked(
        placeholder = "The model didn't load",
        hint = "The model didn't load. Tap Try again, or choose another model.",
    )
}



/**
 * Runtime permissions a built-in tool needs, asked for in context (when the user approves that
 * tool) instead of in a burst at app launch. Empty when nothing extra is needed.
 */
internal fun requiredPermissionsFor(toolName: String?, sdkInt: Int): List<String> = when (toolName) {
    "notify", "set_alarm" ->
        if (sdkInt >= 33) listOf("android.permission.POST_NOTIFICATIONS") else emptyList()
    "add_to_calendar" -> listOf("android.permission.READ_CALENDAR", "android.permission.WRITE_CALENDAR")
    else -> emptyList()
}

/**
 * How much of a streamed reply to show given [shown] characters have "typed out": rounds up to
 * the end of the current word (within [maxExtra] chars) so words appear whole, not letter by letter.
 */
internal fun revealEnd(text: String, shown: Int, maxExtra: Int = 16): Int {
    if (shown >= text.length) return text.length
    var end = shown.coerceAtLeast(0)
    val limit = minOf(text.length, end + maxExtra)
    while (end < limit && !text[end].isWhitespace()) end++
    return end
}
internal enum class ChatStateKind { NO_MODEL, LOADING, ERROR, READY }
