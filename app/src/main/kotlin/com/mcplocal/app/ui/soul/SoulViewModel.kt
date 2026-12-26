package com.mcplocal.app.ui.soul

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.mcplocal.app.McpLocalApp
import com.mcplocal.app.data.SoulPreset
import com.mcplocal.app.data.SoulStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * What the Personality page renders.
 *
 * The saved personality is always the built-in rules ([SoulStore.BASE_SOUL]) plus an optional
 * piece the user writes ([extra]). [replacesBase] is only true for a personality saved by an
 * older version that replaced the built-in rules wholesale; the text is then kept as-is until
 * the user picks a preset or resets.
 */
data class SoulUiState(
    /** The personality in effect right now (what is saved). */
    val saved: String = SoulStore.DEFAULT_SOUL,
    /** The user's own instructions in the editor (unsaved edits included). */
    val extra: String = "",
    val replacesBase: Boolean = false,
    /** True between a successful save and the next edit. */
    val justSaved: Boolean = false,
) {
    /** The full personality text the editor currently represents. */
    val draftSoul: String get() = if (replacesBase) extra.trim() else SoulStore.compose(extra)

    val dirty: Boolean get() = draftSoul.trim() != saved.trim()

    val canSave: Boolean get() = dirty && draftSoul.isNotBlank()

    /** Preset the editor currently matches, if any. */
    val draftPresetName: String? get() = SoulStore.PRESETS.firstOrNull { it.prompt == draftSoul.trim() }?.name

    /** Name of the saved personality for lists: a preset name or "Custom". */
    val savedName: String get() = SoulStore.PRESETS.firstOrNull { it.prompt == saved.trim() }?.name ?: "Custom"
}

/**
 * Owns the Personality editor: preset selection, free-text editing, persistence.
 * Saving immediately re-instructs the engine via [com.mcplocal.app.ui.chat.ChatViewModel]'s
 * instruction collector — no restart needed.
 */
class SoulViewModel(private val soulStore: SoulStore) : ViewModel() {

    private val _uiState = MutableStateFlow(SoulUiState())
    val uiState: StateFlow<SoulUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            soulStore.soul.collect { soul ->
                _uiState.update { current ->
                    // Follow the stored value unless the user has unsaved edits in progress.
                    if (current.dirty) current.copy(saved = soul) else fromSaved(soul, current.justSaved)
                }
            }
        }
    }

    fun onExtraChange(text: String) {
        _uiState.update { it.copy(extra = text.take(SoulStore.MAX_CUSTOM_CHARS), justSaved = false) }
    }

    fun onPresetSelected(preset: SoulPreset) {
        _uiState.update {
            it.copy(extra = SoulStore.extraOf(preset.prompt).orEmpty(), replacesBase = false, justSaved = false)
        }
    }

    /** Puts the editor back to the built-in default (still needs Save). */
    fun resetToDefault() {
        _uiState.update { it.copy(extra = "", replacesBase = false, justSaved = false) }
    }

    /** Throws away unsaved edits. */
    fun discard() {
        _uiState.update { fromSaved(it.saved, justSaved = false) }
    }

    /** Persists the draft; the chat engine picks the change up automatically. */
    fun save() {
        val state = _uiState.value
        if (!state.canSave) return
        viewModelScope.launch {
            soulStore.setSoul(state.draftSoul)
            _uiState.update { it.copy(saved = state.draftSoul.trim(), justSaved = true) }
        }
    }

    /** Wipes the personality back to default and saves it (used by Settings → Reset). */
    fun resetAndSave() {
        viewModelScope.launch {
            soulStore.reset()
            _uiState.value = SoulUiState(justSaved = false)
        }
    }

    private fun fromSaved(soul: String, justSaved: Boolean): SoulUiState {
        val extra = SoulStore.extraOf(soul)
        return SoulUiState(
            saved = soul.trim(),
            extra = extra ?: soul.trim(),
            replacesBase = extra == null,
            justSaved = justSaved,
        )
    }

    companion object {
        /** Factory wiring the ViewModel to the app-scoped dependency graph. */
        val Factory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val app = McpLocalApp.instance
                    ?: error("SoulViewModel created before Application initialized")
                return SoulViewModel(app.soulStore) as T
            }
        }
    }
}
