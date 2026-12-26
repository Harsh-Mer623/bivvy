package com.mcplocal.app.data

import android.content.Context
import com.google.gson.Gson
import com.google.gson.JsonParseException
import com.google.gson.reflect.TypeToken
import com.mcplocal.app.data.secure.AndroidKeystoreKeyProvider
import com.mcplocal.app.data.secure.EncryptedFileStore
import com.mcplocal.app.data.secure.SecretKeyProvider
import com.mcplocal.app.screens.Screen
import com.mcplocal.app.ui.chat.ChatContent
import com.mcplocal.app.ui.chat.ChatMessage
import android.util.Log
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json

/**
 * Persists the current chat conversation to app-private storage so it
 * survives app restarts, encrypted at rest (see [EncryptedFileStore]).
 * One active conversation; "New chat" clears it. Multi-conversation
 * history arrives in a later phase.
 */
class ChatHistoryStore(
    context: Context,
    keyProvider: SecretKeyProvider = AndroidKeystoreKeyProvider,
) {

    private val store = EncryptedFileStore(context.filesDir, "chat_history.json", keyProvider)
    private val gson = Gson()
    private val lock = Any()

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())

    /**
     * Writes happen on one background thread, newest-wins: re-encrypting a long history on the
     * main thread for every message made typing and streaming stutter. [flush] waits for it.
     */
    private val writer = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "chat-history-writer").apply { isDaemon = true }
    }
    private val pendingWrite = AtomicReference<List<ChatMessage>?>(null)

    /** Live conversation contents, restored from disk at construction. */
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    init {
        synchronized(lock) { _messages.value = loadFromDisk() }
    }

    /**
     * Replaces the stored conversation: visible to observers at once, written to disk right after.
     * Only the newest [MAX_MESSAGES] are kept so a months-long chat can't grow without bound.
     */
    fun replaceAll(updated: List<ChatMessage>) {
        val capped = if (updated.size > MAX_MESSAGES) updated.takeLast(MAX_MESSAGES) else updated
        synchronized(lock) { _messages.value = capped }
        pendingWrite.set(capped)
        writer.execute { drainPendingWrite() }
    }

    /** Blocks until everything handed to [replaceAll] is on disk (tests, and before the process may die). */
    fun flush() {
        writer.submit { drainPendingWrite() }.get()
    }

    private fun drainPendingWrite() {
        val toWrite = pendingWrite.getAndSet(null) ?: return
        synchronized(lock) {
            try {
                persist(toWrite)
            } catch (t: Throwable) {
                // Disk full / keystore hiccup: keep the in-memory chat working, try again on the next change.
                Log.e("ChatHistoryStore", "Could not save chat history", t)
            }
        }
    }

    fun clear() = replaceAll(emptyList())

    private fun loadFromDisk(): List<ChatMessage> {
        return try {
            val json = store.read() ?: return emptyList()
            val type = object : TypeToken<List<StoredMessage>>() {}.type
            val stored: List<StoredMessage> = gson.fromJson(json, type) ?: emptyList()
            stored.mapNotNull { it.toChatMessage() }.takeLast(MAX_MESSAGES)
        } catch (_: IOException) {
            emptyList()
        } catch (_: JsonParseException) {
            emptyList()
        } catch (t: Exception) {
            // Anything else (a bad cast from hand-edited JSON, a keystore error) must not stop the app starting.
            Log.e("ChatHistoryStore", "Unreadable chat history, starting empty", t)
            emptyList()
        }
    }

    /** Caller must hold [lock]. The store writes atomically, so a crash never truncates history. */
    private fun persist(updated: List<ChatMessage>) {
        store.write(gson.toJson(updated.map { it.toStored() }))
    }

    /**
     * Gson-friendly DTO for [ChatMessage]. Gson has no built-in support for
     * sealed interfaces, so [ChatContent] is flattened into a `kind`
     * discriminator plus the one field that kind actually uses — the same
     * "explicit, boring code over reflection magic" choice this codebase
     * already makes in its other hand-rolled JSON stores.
     */
    private data class StoredMessage(
        val role: String,
        val kind: String,
        val id: String,
        val text: String? = null,
        val screenJson: String? = null,
    )

    private fun ChatMessage.toStored(): StoredMessage = when (val c = content) {
        is ChatContent.Text -> StoredMessage(role.name, KIND_TEXT, id, text = c.text)
        is ChatContent.ScreenContent -> StoredMessage(
            role.name,
            KIND_SCREEN,
            id,
            screenJson = Json.encodeToString(Screen.serializer(), c.screen),
        )
    }

    private fun StoredMessage.toChatMessage(): ChatMessage? {
        val role = runCatching { ChatMessage.Role.valueOf(role) }.getOrNull() ?: return null
        val content = when (kind) {
            KIND_TEXT -> text?.let { ChatContent.Text(it) }
            KIND_SCREEN -> screenJson?.let { runCatching { Json.decodeFromString(Screen.serializer(), it) }.getOrNull() }
                ?.let { ChatContent.ScreenContent(it) }
            else -> null
        } ?: return null
        return ChatMessage(role, content, id)
    }

    companion object {
        /** Oldest messages beyond this are dropped from storage (the model only ever sees the recent ones anyway). */
        const val MAX_MESSAGES = 500

        private const val KIND_TEXT = "text"
        private const val KIND_SCREEN = "screen"
    }
}
