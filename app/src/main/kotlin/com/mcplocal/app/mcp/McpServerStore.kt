package com.mcplocal.app.mcp

import android.content.Context
import com.google.gson.Gson
import com.google.gson.JsonParseException
import com.google.gson.reflect.TypeToken
import com.mcplocal.app.data.secure.AndroidKeystoreKeyProvider
import com.mcplocal.app.data.secure.EncryptedFileStore
import com.mcplocal.app.data.secure.SecretKeyProvider
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * A user-configured MCP server — either remote (Streamable HTTP) or local
 * (a stdio process run inside the on-device Linux sandbox). Exactly one of
 * [url] or [command] is set; [isStdio] is the read of that which the rest
 * of the app should use rather than checking the fields directly.
 *
 * [headers] (HTTP) are sent on every request — typically an auth token,
 * e.g. `{"x-api-token": "secret"}`. [command]/[args]/[env] (stdio) mirror
 * the same fields Claude Desktop's `mcpServers` config uses for a local
 * server, e.g. `{"command": "npx", "args": ["-y", "pkg"], "env": {...}}`.
 */
data class McpServer(
    val name: String,
    val enabled: Boolean = true,
    val url: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val command: String? = null,
    val args: List<String> = emptyList(),
    val env: Map<String, String> = emptyMap(),
) {
    val isStdio: Boolean get() = command != null
}

/**
 * Persists the user's MCP server list to app-private storage (JSON),
 * encrypted at rest because [McpServer.headers] and [McpServer.env]
 * routinely carry API tokens (see [EncryptedFileStore]).
 */
class McpServerStore(
    context: Context,
    keyProvider: SecretKeyProvider = AndroidKeystoreKeyProvider,
) {

    private val store = EncryptedFileStore(context.filesDir, "mcp_servers.json", keyProvider)
    private val gson = Gson()
    private val lock = Any()

    private val _servers = MutableStateFlow<List<McpServer>>(emptyList())

    /** Live server list. */
    val servers: StateFlow<List<McpServer>> = _servers.asStateFlow()

    init {
        synchronized(lock) { _servers.value = loadFromDisk() }
    }

    fun add(server: McpServer): Boolean = tryAdd(server) == AddResult.Added

    /** Like [add] but says why it failed, so the UI can tell "already exists" from "couldn't save". */
    fun tryAdd(server: McpServer): AddResult = synchronized(lock) {
        val current = _servers.value
        if (current.any { it.name.equals(server.name, ignoreCase = true) }) return AddResult.DuplicateName
        if (persist(current + server)) AddResult.Added else AddResult.SaveFailed
    }

    /** Deletes the server and, with it, its saved headers/env (the encrypted file is rewritten without them). */
    fun remove(name: String) = synchronized(lock) {
        persist(_servers.value.filterNot { it.name.equals(name, ignoreCase = true) })
        Unit
    }

    fun setEnabled(name: String, enabled: Boolean) = synchronized(lock) {
        persist(_servers.value.map { if (it.name.equals(name, ignoreCase = true)) it.copy(enabled = enabled) else it })
        Unit
    }

    private fun loadFromDisk(): List<McpServer> {
        return try {
            val json = store.read() ?: return emptyList()
            val type = object : TypeToken<List<McpServer>>() {}.type
            val loaded: List<McpServer?>? = gson.fromJson(json, type)
            loaded.orEmpty().filterNotNull().mapNotNull(::sanitizeLoaded)
        } catch (_: IOException) {
            emptyList()
        } catch (_: JsonParseException) {
            emptyList()
        }
    }

    /**
     * Caller must hold [lock]. The store writes atomically, so a crash never truncates it.
     * A failed write (disk full) leaves the in-memory list untouched, so the screen never
     * shows a change that would vanish on restart; returns false in that case.
     */
    private fun persist(updated: List<McpServer>): Boolean {
        try {
            store.write(gson.toJson(updated))
        } catch (_: IOException) {
            return false
        } catch (_: java.security.GeneralSecurityException) {
            return false
        }
        _servers.value = updated
        return true
    }
}

enum class AddResult { Added, DuplicateName, SaveFailed }

/**
 * Gson builds [McpServer] without running Kotlin's constructor, so a field missing from an older
 * saved file arrives as null despite its non-null type (and would crash at connect time). Puts
 * the defaults back; drops entries too broken to use (no name, or neither url nor command).
 */
@Suppress("USELESS_CAST", "UNNECESSARY_SAFE_CALL", "SENSELESS_COMPARISON")
internal fun sanitizeLoaded(server: McpServer): McpServer? {
    val name = (server.name as String?)?.takeIf { it.isNotBlank() } ?: return null
    if (server.url == null && server.command == null) return null
    return McpServer(
        name = name,
        enabled = server.enabled,
        url = server.url,
        headers = (server.headers as Map<String, String>?) ?: emptyMap(),
        command = server.command,
        args = (server.args as List<String>?) ?: emptyList(),
        env = (server.env as Map<String, String>?) ?: emptyMap(),
    )
}
