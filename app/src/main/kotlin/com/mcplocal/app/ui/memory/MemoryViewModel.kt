package com.mcplocal.app.ui.memory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.mcplocal.app.McpLocalApp
import com.mcplocal.app.data.Memory
import com.mcplocal.app.data.MemoryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Owns the Memory page: listing, adding, editing and deleting long-term memories. */
class MemoryViewModel(private val repository: MemoryRepository) : ViewModel() {

    val memories: StateFlow<List<Memory>> = repository.memories

    /** Disk writes (encrypt + rename) run off the main thread. */
    private fun io(block: () -> Unit) {
        viewModelScope.launch(Dispatchers.IO) { runCatching(block) }
    }

    fun delete(memory: Memory) = io { repository.delete(memory.content) }

    /** Undo for [delete]. */
    fun restore(memory: Memory) = io { repository.restore(memory) }

    fun clearAll() = io { repository.deleteAll() }

    /** Saves a new memory typed by the user. Duplicates and blanks are ignored (the dialog prevents blanks). */
    fun add(content: String, category: String) = io { repository.add(content, category) }

    fun edit(original: Memory, content: String, category: String) = io { repository.update(original, content, category) }

    /** True if [content] is already stored (case-insensitive), for inline validation in the editor. */
    fun isDuplicate(content: String, ignoring: Memory? = null): Boolean {
        val trimmed = content.trim()
        return memories.value.any { it.createdAt != ignoring?.createdAt && it.content.equals(trimmed, ignoreCase = true) }
    }

    fun exportText(): String = repository.exportText()

    companion object {
        /** Factory wiring the ViewModel to the app-scoped dependency graph. */
        val Factory: ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                val app = McpLocalApp.instance
                    ?: error("MemoryViewModel created before Application initialized")
                return MemoryViewModel(app.memoryRepository) as T
            }
        }
    }
}
