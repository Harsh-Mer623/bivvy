package com.mcplocal.app.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.mcplocal.app.McpLocalApp
import com.mcplocal.app.data.AppSettings
import com.mcplocal.app.data.SettingsStore
import com.mcplocal.app.data.ToolApprovalStore
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Everything the Settings pages render. [alwaysAllowedTools] includes the untouched built-in defaults. */
data class SettingsUiState(val settings: AppSettings = AppSettings(), val alwaysAllowedTools: Set<String> = emptySet())

/** Owns app-wide settings, the tool-approval list and the storage figures. */
class SettingsViewModel(
    private val settingsStore: SettingsStore,
    private val toolApprovalStore: ToolApprovalStore,
    private val filesDir: File? = null,
) : ViewModel() {

    val uiState: StateFlow<SettingsUiState> =
        combine(settingsStore.settings, toolApprovalStore.alwaysAllowed) { settings, tools ->
            SettingsUiState(settings, tools)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), SettingsUiState())

    private val _storage = MutableStateFlow<StorageUsage?>(null)

    /** Null until the first measurement finishes (it walks the files directory off the main thread). */
    internal val storage: StateFlow<StorageUsage?> = _storage.asStateFlow()

    fun setWebToolsEnabled(enabled: Boolean) = settingsStore.update { it.copy(webToolsEnabled = enabled) }
    fun setHeartbeatEnabled(enabled: Boolean) = settingsStore.update { it.copy(heartbeatEnabled = enabled) }
    fun setActiveHours(start: Int, end: Int) = settingsStore.update { it.copy(quietHoursStart = start, quietHoursEnd = end) }

    /** Takes effect the next time a model is loaded ("New chat" doesn't reload the model, only "Use"/import does). */
    fun setContextTokens(tokens: Int) = settingsStore.update { it.copy(contextTokens = tokens) }

    /** Switches a tool between "allowed without asking" and "ask first". */
    fun setToolAllowed(key: String, allowed: Boolean) {
        if (allowed) toolApprovalStore.setAlwaysAllowed(key) else toolApprovalStore.reset(key)
    }

    fun revokeAlwaysAllow(toolName: String) = toolApprovalStore.reset(toolName)

    /** Makes every tool ask first again, including the built-in defaults. */
    fun revokeAll(keys: Collection<String>) = keys.forEach(toolApprovalStore::reset)

    /** Back to default approvals and default settings (does not touch chats, memories or models). */
    fun resetSettings() {
        settingsStore.reset()
        toolApprovalStore.resetAll()
    }

    fun refreshStorage() {
        val dir = filesDir ?: return
        viewModelScope.launch {
            _storage.value = withContext(Dispatchers.IO) { StorageUsage.measure(dir) }
        }
    }

    companion object {
        private const val STOP_TIMEOUT_MS = 5_000L

        val Factory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val app = McpLocalApp.instance ?: error("SettingsViewModel created before Application initialized")
                return SettingsViewModel(app.settingsStore, app.toolApprovalStore, app.filesDir) as T
            }
        }
    }
}
