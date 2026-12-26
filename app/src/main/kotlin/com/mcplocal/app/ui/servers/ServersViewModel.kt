package com.mcplocal.app.ui.servers

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.mcplocal.app.McpLocalApp
import com.mcplocal.app.data.ToolApprovalStore
import com.mcplocal.app.mcp.AddResult
import com.mcplocal.app.mcp.ConnectionProblem
import com.mcplocal.app.mcp.CuratedMcpServer
import com.mcplocal.app.mcp.McpManager
import com.mcplocal.app.mcp.McpServer
import com.mcplocal.app.mcp.McpServerState
import com.mcplocal.app.mcp.McpServerStore
import com.mcplocal.app.mcp.UrlCheck
import com.mcplocal.app.mcp.checkConnectionName
import com.mcplocal.app.mcp.checkServerUrl
import com.mcplocal.app.mcp.describeConnectionError
import com.mcplocal.app.mcp.suggestNameFromUrl
import com.mcplocal.app.mcp.urlIdentity
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Where the "Add a connection" sheet is: idle, testing the server, failed (with the reason), or finished. */
sealed interface AddProgress {
    data object Idle : AddProgress

    data class Testing(val name: String) : AddProgress

    /** The test connection failed. [server] is kept so the user can still "Add anyway" (e.g. while offline). */
    data class Failed(val problem: ConnectionProblem, val server: McpServer) : AddProgress

    /** Saved; the sheet should close. */
    data class Done(val name: String) : AddProgress
}

/** Everything the Servers tab renders. */
data class ServersUiState(
    val configured: List<McpServerState> = emptyList(),
    val stored: List<McpServer> = emptyList(),
    val message: String? = null,
    val add: AddProgress = AddProgress.Idle,
    /** A connection to bring into view (the list scrolls to the top once, then this is cleared). */
    val focus: String? = null,
)

/**
 * Owns MCP server configuration: add/remove curated or custom servers,
 * connect/disconnect, and surfaces per-server tool lists.
 *
 * [onServerRemoved] is called with the name of a removed connection so the caller can drop anything
 * keyed to it (saved "always allow" approvals) — otherwise a different server later added under
 * the same name would silently inherit them.
 */
class ServersViewModel(
    private val store: McpServerStore,
    private val manager: McpManager,
    private val onServerRemoved: (String) -> Unit = {},
) : ViewModel() {

    private val _uiState = MutableStateFlow(ServersUiState(stored = store.servers.value))
    val uiState: StateFlow<ServersUiState> = _uiState.asStateFlow()

    /** Servers whose automatic connect has been started, so a second store emission can't start another. Main thread only. */
    private val autoStarted = mutableSetOf<String>()
    private var addJob: Job? = null

    init {
        viewModelScope.launch {
            store.servers.collect { servers ->
                _uiState.update { it.copy(stored = servers) }
                // A server switched off or removed may be started again later.
                val enabledNames = servers.filter { it.enabled }.map { it.name }.toSet()
                autoStarted.retainAll(enabledNames)
                // Auto-connect enabled servers on start / after add. Each in its own coroutine:
                // one slow server (a first-time sandbox setup can take minutes) must not hold up the rest.
                servers.filter { it.enabled }.forEach { server ->
                    val alreadyListed = _uiState.value.configured.any { it.server.name == server.name }
                    if (!alreadyListed && autoStarted.add(server.name)) {
                        launchConnect(server)
                    }
                }
            }
        }
        viewModelScope.launch {
            manager.states.collect { states -> _uiState.update { it.copy(configured = states) } }
        }
    }

    private fun launchConnect(server: McpServer) {
        viewModelScope.launch { manager.connect(server) }
    }

    // ─── Add ────────────────────────────────────────────────────────────────

    /**
     * Connects to the server first and saves it only if that works, so a typo never leaves a dead
     * entry behind. Progress and the plain-language failure reason land in [ServersUiState.add].
     */
    fun testAndAdd(rawName: String, rawUrl: String, headers: Map<String, String>) {
        if (_uiState.value.add is AddProgress.Testing) return
        val server = buildServer(rawName, rawUrl, headers) ?: return
        addJob = viewModelScope.launch {
            _uiState.update { it.copy(add = AddProgress.Testing(server.name)) }
            val result = manager.connect(server)
            if (result.isSuccess) {
                autoStarted.add(server.name) // already connected: the store emission must not connect it again
                when (store.tryAdd(server)) {
                    AddResult.Added -> _uiState.update {
                        it.copy(
                            add = AddProgress.Done(server.name),
                            message = "${server.name} connected · ${result.getOrDefault(0)} ${if (result.getOrDefault(0) == 1) "tool" else "tools"}",
                            focus = server.name,
                        )
                    }
                    AddResult.DuplicateName -> failAdd(server, "A connection named ${server.name} already exists.")
                    AddResult.SaveFailed -> failAdd(server, "Couldn't save it on this phone. Is storage full?")
                }
            } else {
                manager.forget(server.name)
                val problem = describeConnectionError(result.exceptionOrNull() ?: IllegalStateException("Unknown"))
                _uiState.update { it.copy(add = AddProgress.Failed(problem, server)) }
            }
        }
    }

    private suspend fun failAdd(server: McpServer, reason: String) {
        autoStarted.remove(server.name)
        manager.disconnect(server.name)
        _uiState.update { it.copy(add = AddProgress.Idle, message = reason) }
    }

    /** "Add anyway": save a server the test couldn't reach (offline, server asleep). It shows its status in the list. */
    fun saveWithoutTest() {
        val failed = _uiState.value.add as? AddProgress.Failed ?: return
        val server = failed.server
        when (store.tryAdd(server)) {
            AddResult.Added -> _uiState.update {
                it.copy(add = AddProgress.Done(server.name), message = "${server.name} added. Connecting…", focus = server.name)
            }
            AddResult.DuplicateName -> _uiState.update { it.copy(add = AddProgress.Idle, message = "A connection named ${server.name} already exists.") }
            AddResult.SaveFailed -> _uiState.update { it.copy(message = "Couldn't save it on this phone. Is storage full?") }
        }
    }

    /** The sheet was closed or the user edited the form: abandon any test in flight and clear the result. */
    fun resetAdd() {
        val current = _uiState.value.add
        if (current is AddProgress.Testing) {
            addJob?.cancel()
            viewModelScope.launch { manager.disconnect(current.name) }
        }
        addJob = null
        if (current !is AddProgress.Idle) _uiState.update { it.copy(add = AddProgress.Idle) }
    }

    /** Server definition from the form, or null (with [ServersUiState.message] set) if it can't be valid. */
    private fun buildServer(rawName: String, rawUrl: String, headers: Map<String, String>): McpServer? {
        val urlCheck = checkServerUrl(rawUrl) as? UrlCheck.Valid
        if (urlCheck == null) {
            _uiState.update { it.copy(message = "That server address isn't valid.") }
            return null
        }
        val name = rawName.trim().ifEmpty { suggestNameFromUrl(urlCheck.url) }
        val nameError = checkConnectionName(name, _uiState.value.stored.map { it.name })
        if (nameError != null) {
            _uiState.update { it.copy(message = nameError) }
            return null
        }
        return McpServer(name = name, url = urlCheck.url, headers = headers)
    }

    /** One-tap add from the starter list. It appears in the list at once and shows its own connecting/failed status. */
    fun addCurated(curated: CuratedMcpServer) {
        val stored = _uiState.value.stored
        if (stored.any { it.name.equals(curated.name, ignoreCase = true) || urlIdentity(it.url.orEmpty()) == urlIdentity(curated.url) }) {
            _uiState.update { it.copy(message = "${curated.name} is already in your list.") }
            return
        }
        when (store.tryAdd(McpServer(name = curated.name, url = curated.url))) {
            AddResult.Added -> _uiState.update { it.copy(message = "${curated.name} added. Connecting…", focus = curated.name) }
            AddResult.DuplicateName -> _uiState.update { it.copy(message = "${curated.name} is already in your list.") }
            AddResult.SaveFailed -> _uiState.update { it.copy(message = "Couldn't save it on this phone. Is storage full?") }
        }
    }

    /**
     * Adds servers the user already reviewed in the import preview. Skips ones whose name or
     * address is already in the list.
     */
    fun importServers(servers: List<McpServer>) {
        var added = 0
        var skipped = 0
        var failed = false
        servers.forEach { server ->
            val stored = _uiState.value.stored
            val sameUrl = server.url != null && stored.any { it.url != null && urlIdentity(it.url) == urlIdentity(server.url) }
            if (sameUrl) {
                skipped++
            } else {
                when (store.tryAdd(server)) {
                    AddResult.Added -> added++
                    AddResult.DuplicateName -> skipped++
                    AddResult.SaveFailed -> failed = true
                }
                // tryAdd updated the store synchronously; mirror it so the next entry's duplicate check sees it.
                _uiState.update { it.copy(stored = store.servers.value) }
            }
        }
        val summary = buildString {
            if (failed) append("Couldn't save on this phone. Is storage full? ")
            append(if (added == 0) "Nothing new was added" else "Added $added connection${if (added == 1) "" else "s"}")
            if (skipped > 0) append(". Skipped $skipped you already have")
            append(".")
        }
        _uiState.update { it.copy(message = summary, focus = servers.firstOrNull()?.name.takeIf { added > 0 }) }
    }

    // ─── Manage ─────────────────────────────────────────────────────────────

    /** Deletes the connection and everything saved with it: its headers/env and any "always allow" it was granted. */
    fun remove(name: String) {
        autoStarted.remove(name)
        manager.forget(name)
        store.remove(name)
        viewModelScope.launch { manager.disconnect(name) }
        onServerRemoved(name)
        _uiState.update { it.copy(message = "$name removed") }
    }

    fun toggleEnabled(name: String, enabled: Boolean) {
        store.setEnabled(name, enabled)
        if (!enabled) viewModelScope.launch { manager.disconnect(name) }
    }

    fun reconnect(name: String) {
        val server = _uiState.value.stored.firstOrNull { it.name == name } ?: return
        autoStarted.add(name)
        launchConnect(server)
    }

    fun dismissMessage() = _uiState.update { it.copy(message = null) }

    fun consumeFocus() = _uiState.update { it.copy(focus = null) }

    companion object {
        /** Factory wiring the ViewModel to the app-scoped dependency graph. */
        val Factory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val app = McpLocalApp.instance
                    ?: error("ServersViewModel created before Application initialized")
                val approvals = app.toolApprovalStore
                return ServersViewModel(app.mcpServerStore, app.mcpManager) { name -> revokeApprovals(approvals, name) } as T
            }
        }

        /** Forgets every saved "always allow" tied to [serverName]: its tools (`name__tool`) and model use (`sampling:name`). */
        internal fun revokeApprovals(approvals: ToolApprovalStore, serverName: String) {
            val prefix = "${serverName}__"
            approvals.alwaysAllowed.value
                .filter { it.startsWith(prefix) || it == ToolApprovalStore.samplingKey(serverName) }
                .forEach(approvals::reset)
        }
    }
}
