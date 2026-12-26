package com.mcplocal.app.data

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.mcplocal.app.data.secure.AndroidKeystoreKeyProvider
import com.mcplocal.app.data.secure.EncryptedFileStore
import com.mcplocal.app.data.secure.SecretKeyProvider
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** One long-term memory: a stable fact/preference/learning about the user. */
data class Memory(
    val content: String,
    val category: String,
    val hitCount: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
)

/**
 * File-backed long-term memory store: JSON, encrypted at rest with a
 * Keystore key (see [EncryptedFileStore]), in app-private storage.
 *
 * Promotion rule (mirrors Kai 9000): a memory retrieved [PROMOTION_HITS] or
 * more times is considered proven useful and gets injected into the system
 * prompt automatically.
 *
 * [Memory.createdAt] doubles as the identity of a memory, so it is kept unique
 * (two memories saved in the same millisecond, or loaded from an older file that
 * lacked the field, are nudged apart).
 *
 * Deliberately not Room: the dataset is small, and an encrypted JSON file
 * gives the at-rest protection without KSP codegen or SQLCipher's native
 * library (decision recorded in docs/PHASE-2-PLAN.md, F4).
 */
class MemoryRepository(
    context: Context,
    keyProvider: SecretKeyProvider = AndroidKeystoreKeyProvider,
) {

    private val directory: File = context.filesDir
    private val store = EncryptedFileStore(directory, STORE_NAME, keyProvider)
    private val gson = Gson()
    private val lock = Any()

    private val _memories = MutableStateFlow<List<Memory>>(emptyList())

    /** Live list of all memories, newest first. */
    val memories: StateFlow<List<Memory>> = _memories.asStateFlow()

    init {
        synchronized(lock) { _memories.value = loadFromDisk() }
    }

    /** Stores [content]; returns false when empty or an identical memory already exists. */
    fun add(content: String, category: String): Boolean {
        val trimmed = content.trim().take(MAX_CONTENT_CHARS)
        if (trimmed.isEmpty()) return false
        synchronized(lock) {
            val current = _memories.value
            if (current.any { it.content.equals(trimmed, ignoreCase = true) }) return false
            val created = maxOf(System.currentTimeMillis(), (current.maxOfOrNull { it.createdAt } ?: 0L) + 1)
            persist(current + Memory(trimmed, normalizeCategory(category), createdAt = created))
        }
        return true
    }

    /**
     * Rewrites the text/category of [original] (identified by [Memory.createdAt]), keeping its
     * usage count. Returns false if it no longer exists, the text is empty, or it would
     * duplicate another memory.
     */
    fun update(original: Memory, newContent: String, newCategory: String): Boolean {
        val trimmed = newContent.trim().take(MAX_CONTENT_CHARS)
        if (trimmed.isEmpty()) return false
        synchronized(lock) {
            val current = _memories.value
            val target = current.firstOrNull { it.createdAt == original.createdAt } ?: return false
            if (current.any { it.createdAt != target.createdAt && it.content.equals(trimmed, ignoreCase = true) }) return false
            persist(
                current.map {
                    if (it.createdAt == target.createdAt) it.copy(content = trimmed, category = normalizeCategory(newCategory)) else it
                },
            )
        }
        return true
    }

    /** Puts a just-deleted memory back exactly as it was (the "Undo" after deleting). */
    fun restore(memory: Memory): Boolean {
        synchronized(lock) {
            val current = _memories.value
            if (current.any { it.content.equals(memory.content, ignoreCase = true) }) return false
            val created = if (current.any { it.createdAt == memory.createdAt }) {
                (current.maxOfOrNull { it.createdAt } ?: 0L) + 1
            } else {
                memory.createdAt
            }
            persist(current + memory.copy(createdAt = created))
        }
        return true
    }

    /**
     * Case-insensitive substring search over content and category. Every
     * returned memory (at most [limit]) has its hit counter incremented — repeated
     * usefulness drives promotion into the system prompt.
     */
    fun search(query: String, limit: Int = 5): List<String> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()
        synchronized(lock) {
            val lowered = trimmed.lowercase()
            val matches = _memories.value.filter {
                it.content.lowercase().contains(lowered) || it.category.lowercase().contains(lowered)
            }.take(limit)
            if (matches.isEmpty()) return emptyList()
            val hitIds = matches.map { it.createdAt }.toSet()
            persist(
                _memories.value.map { memory ->
                    if (memory.createdAt in hitIds) memory.copy(hitCount = memory.hitCount + 1) else memory
                },
            )
            return matches.map { it.content }
        }
    }

    /** Deletes memories whose content matches [content] exactly (ignoring case). */
    fun delete(content: String): Int {
        val trimmed = content.trim().lowercase()
        synchronized(lock) {
            val updated = _memories.value.filterNot { it.content.lowercase() == trimmed }
            val removed = _memories.value.size - updated.size
            if (removed > 0) persist(updated)
            return removed
        }
    }

    fun deleteAll() = synchronized(lock) { persist(emptyList()) }

    /** Memories proven useful enough to inject into the system prompt. */
    fun promotedContents(): List<String> =
        _memories.value.filter { it.hitCount >= PROMOTION_HITS }.map { it.content }

    /** Plain-text export, one memory per line, newest first (for the Share action). */
    fun exportText(): String = formatExport(_memories.value)

    /** Shape of an entry on disk; every field nullable so files from older versions still load. */
    private data class StoredMemory(
        val content: String? = null,
        val category: String? = null,
        val hitCount: Int? = null,
        val createdAt: Long? = null,
    )

    private fun loadFromDisk(): List<Memory> {
        val json = try {
            store.read()
        } catch (e: Exception) {
            Log.e(TAG, "Could not read memories; starting empty", e)
            null
        } ?: return emptyList()
        return try {
            val type = object : TypeToken<List<StoredMemory?>>() {}.type
            val stored: List<StoredMemory?> = gson.fromJson(json, type) ?: emptyList()
            normalize(stored.filterNotNull().map { Memory(it.content.orEmpty(), it.category.orEmpty(), it.hitCount ?: 0, it.createdAt ?: 0L) })
        } catch (e: Exception) {
            // Unparseable: keep a copy next to the store before the next save overwrites it.
            Log.e(TAG, "Memories file is not valid JSON; keeping a .corrupt copy and starting empty", e)
            runCatching {
                File(directory, "$STORE_NAME.enc").copyTo(File(directory, "$STORE_NAME.enc.corrupt"), overwrite = true)
            }
            emptyList()
        }
    }

    /** Caller must hold [lock]. The store writes atomically, so a crash never truncates it. */
    private fun persist(updated: List<Memory>) {
        store.write(gson.toJson(updated))
        _memories.value = updated.sortedByDescending { it.createdAt }
    }

    companion object {
        private const val TAG = "MemoryRepository"
        private const val STORE_NAME = "memories.json"

        /** A memory retrieved this many times gets promoted into the system prompt. */
        const val PROMOTION_HITS = 5

        /** One memory is a sentence or two; this keeps the system prompt from ballooning. */
        const val MAX_CONTENT_CHARS = 600

        val CATEGORIES = listOf("fact", "preference", "learning")

        internal fun normalizeCategory(category: String): String = category.trim().lowercase().ifEmpty { "fact" }

        /**
         * Cleans entries from disk: drops blank/duplicate text, defaults a missing category,
         * and gives every entry a distinct, non-zero createdAt (older files may lack it).
         */
        internal fun normalize(loaded: List<Memory>): List<Memory> {
            val seenText = HashSet<String>()
            val usedIds = HashSet<Long>()
            var fallbackId = 1L
            val result = ArrayList<Memory>(loaded.size)
            for (m in loaded) {
                val text = m.content.trim()
                if (text.isEmpty() || !seenText.add(text.lowercase())) continue
                var id = m.createdAt
                if (id <= 0L) id = fallbackId++
                while (!usedIds.add(id)) id += 1
                result += Memory(text, normalizeCategory(m.category), m.hitCount.coerceAtLeast(0), id)
            }
            return result.sortedByDescending { it.createdAt }
        }

        internal fun formatExport(memories: List<Memory>): String =
            memories.sortedByDescending { it.createdAt }.joinToString("\n") { "- [${it.category}] ${it.content.replace('\n', ' ')}" }
    }
}
