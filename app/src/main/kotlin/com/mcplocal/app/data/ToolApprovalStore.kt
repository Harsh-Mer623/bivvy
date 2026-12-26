package com.mcplocal.app.data

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Persists which tools the user has said "always allow" to. Absence means
 * "ask" — there is deliberately no persisted "always deny": a single deny
 * only applies to that one call (see `ChatViewModel`'s approval flow), so
 * the user isn't stuck if they misclick.
 *
 * The built-in low-risk tools ([DEFAULT_PRE_APPROVED]) start allowed, but the user
 * can switch any of them back to "ask"; that choice is remembered in a separate
 * `revoked` list so it survives a restart (re-deriving the defaults alone would
 * silently re-allow them).
 *
 * File format: `{"allowed":[...],"revoked":[...]}`. The original format was a bare
 * JSON array of allowed names; it is still read (and rewritten in the new shape on
 * the next change).
 */
class ToolApprovalStore(
    context: Context,
    private val preApproved: Set<String> = DEFAULT_PRE_APPROVED,
) {

    private val file = File(context.filesDir, "tool_approvals.json")
    private val gson = Gson()
    private val lock = Any()

    /** Names the user explicitly allowed (never includes defaults). */
    private var userAllowed: Set<String> = emptySet()

    /** Default tools the user switched back to "ask". */
    private var userRevoked: Set<String> = emptySet()

    private val _alwaysAllowed = MutableStateFlow<Set<String>>(emptySet())

    /** Live set of tool names that may run without asking (user choices plus untouched defaults). */
    val alwaysAllowed: StateFlow<Set<String>> = _alwaysAllowed.asStateFlow()

    init {
        synchronized(lock) {
            loadFromDisk()
            publish()
        }
    }

    /** `true` if this tool may run without asking; `null` means the caller must ask. */
    fun isAllowed(toolName: String): Boolean? =
        if (toolName in _alwaysAllowed.value) true else null

    fun setAlwaysAllowed(toolName: String) = synchronized(lock) {
        userAllowed = userAllowed + toolName
        userRevoked = userRevoked - toolName
        persist()
    }

    /** Reverts a tool back to "ask" — a no-op for tools that were never always-allowed. Survives restart even for defaults. */
    fun reset(toolName: String) = synchronized(lock) {
        userAllowed = userAllowed - toolName
        if (toolName in preApproved) userRevoked = userRevoked + toolName
        persist()
    }

    /** Back to the built-in defaults: forgets every user choice (Settings → "Reset app data"). */
    fun resetAll() = synchronized(lock) {
        userAllowed = emptySet()
        userRevoked = emptySet()
        persist()
    }

    private fun publish() {
        _alwaysAllowed.value = (preApproved - userRevoked) + userAllowed
    }

    private fun loadFromDisk() {
        if (!file.exists()) return
        try {
            val root = JsonParser.parseString(file.readText())
            when {
                root is JsonArray -> userAllowed = root.strings()
                root is JsonObject -> {
                    userAllowed = root.get("allowed").strings()
                    userRevoked = root.get("revoked").strings()
                }
                // JsonNull / empty file: nothing saved.
            }
        } catch (e: Exception) {
            // Corrupt file: fall back to defaults (everything non-default asks again, which
            // is the safe direction) and keep the bad copy for inspection.
            Log.e(TAG, "tool_approvals.json unreadable; using defaults", e)
            runCatching { file.renameTo(File(file.parentFile, file.name + ".corrupt")) }
            userAllowed = emptySet()
            userRevoked = emptySet()
        }
    }

    private fun JsonElement?.strings(): Set<String> {
        if (this == null || this !is JsonArray) return emptySet()
        return mapNotNull { e -> if (e.isJsonPrimitive) e.asString.takeIf { it.isNotBlank() } else null }.toSet()
    }

    /**
     * Caller must hold [lock]. Writes via temp file + rename so a crash never truncates
     * the store. In-memory state is updated even if the write fails, so a full disk can't
     * crash the Revoke button.
     */
    private fun persist() {
        publish()
        try {
            val partial = File(file.parentFile, file.name + ".part")
            // Defaults are re-derived at construction, so a change to DEFAULT_PRE_APPROVED
            // takes effect for existing installs; only deviations from them are written.
            val body = mapOf(
                "allowed" to (userAllowed - preApproved).sorted(),
                "revoked" to userRevoked.intersect(preApproved).sorted(),
            )
            partial.writeText(gson.toJson(body))
            if (!partial.renameTo(file)) {
                file.delete()
                check(partial.renameTo(file)) { "Could not persist tool approvals" }
            }
        } catch (e: IOException) {
            Log.w(TAG, "Could not save tool approvals", e)
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Could not save tool approvals", e)
        }
    }

    /** A user-facing name and one-line explanation for an approval key. */
    data class Label(val title: String, val detail: String?)

    companion object {
        private const val TAG = "ToolApprovalStore"
        private const val SAMPLING_PREFIX = "sampling:"

        /**
         * Approval key for "this MCP server may always use the on-device model"
         * (Phase 2, F1). Stored alongside tool names; tool names never contain
         * ':' (MCP tools are namespaced `server__tool`), so the two can't collide.
         */
        fun samplingKey(serverName: String): String = SAMPLING_PREFIX + serverName

        /** Human-readable label for an entry in [alwaysAllowed], for the Settings list. */
        fun displayName(key: String): String = describe(key).title

        /** Plain-language title + detail for any approval key (built-in tool, MCP tool, or sampling grant). */
        fun describe(key: String): Label {
            if (key.startsWith(SAMPLING_PREFIX)) {
                return Label("${key.removePrefix(SAMPLING_PREFIX)} can use your model", "A connection may ask the on-device model to write for it.")
            }
            BUILTIN_LABELS[key]?.let { return it }
            val delimiter = key.indexOf("__")
            if (delimiter > 0 && delimiter + 2 < key.length) {
                val server = key.substring(0, delimiter)
                val tool = key.substring(delimiter + 2).replace('_', ' ')
                return Label(tool.replaceFirstChar { it.uppercase() }, "From the connection \"$server\"")
            }
            return Label(key.replace('_', ' ').replaceFirstChar { it.uppercase() }, null)
        }

        private val BUILTIN_LABELS = mapOf(
            "notify" to Label("Show a notification", "Posts a message in your notification shade."),
            "set_alarm" to Label("Set alarms", "Schedules an alarm at a time you ask for."),
            "set_torch" to Label("Flashlight", "Turns the flashlight on or off."),
            "vibrate" to Label("Vibrate", "Buzzes the phone briefly."),
            "open_wifi_panel" to Label("Open Wi-Fi panel", "Shows the system Wi-Fi switch. You do the toggling."),
            "add_to_calendar" to Label("Add calendar events", "Creates an event in your calendar."),
            "get_device_info" to Label("Read battery and storage", "Battery level, free space and connection type. Nothing leaves the phone."),
            "render_screen" to Label("Show cards in chat", "Draws buttons and forms inside the conversation."),
            "save_memory" to Label("Save to memory", "Remembers a fact about you."),
            "search_memories" to Label("Look up memory", "Reads what it remembers about you."),
            "delete_memory" to Label("Forget a memory", "Deletes one memory when you ask it to."),
            "search" to Label("Search the web", "Sends your query to a search site."),
            "fetch_page" to Label("Read a web page", "Downloads a page from the internet."),
        )

        /** Local-only, low-risk built-ins the user shouldn't have to approve on first use. */
        val DEFAULT_PRE_APPROVED = setOf(
            "notify", "set_alarm", "set_torch", "vibrate", "open_wifi_panel",
            "add_to_calendar", "get_device_info", "render_screen",
            "save_memory", "search_memories",
        )
    }
}
