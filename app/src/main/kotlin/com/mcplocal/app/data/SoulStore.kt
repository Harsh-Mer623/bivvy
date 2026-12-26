package com.mcplocal.app.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore by preferencesDataStore(name = "settings")

/** One selectable personality preset. */
data class SoulPreset(
    val name: String,
    val prompt: String,
    /** One plain line shown under the name on the Personality page. */
    val description: String = "",
)

/**
 * Persists the user's editable "Soul" — the personality/system prompt injected
 * into every conversation. Backed by DataStore; survives restarts.
 */
class SoulStore(private val context: Context) {

    /** Current soul text; emits again whenever the user saves a new one. */
    val soul: Flow<String> = context.settingsDataStore.data.map { it[KEY_SOUL] ?: DEFAULT_SOUL }

    suspend fun setSoul(text: String) {
        context.settingsDataStore.edit { it[KEY_SOUL] = text.trim() }
    }

    /** Back to [DEFAULT_SOUL]. */
    suspend fun reset() {
        context.settingsDataStore.edit { it.remove(KEY_SOUL) }
    }

    companion object {
        private val KEY_SOUL = stringPreferencesKey("soul")

        /** Instructions every soul builds upon. Tool availability itself comes from the
         * model's native tool-calling schema, not from prose here — see `ChatViewModel`. */
        const val BASE_SOUL =
            "You are a private, offline assistant running on the user's phone. " +
                "Be honest, direct, and concise.\n" +
                "You have tools available (memory, device actions, and any connected MCP " +
                "servers) — call them when they help answer the user, but only when the user " +
                "asks for the action or shares a stable personal fact worth remembering. " +
                "If asked what tools, servers, or capabilities you have, check your actual " +
                "tool list and answer from that — never guess or say you have none without " +
                "checking. Some tool calls will ask the user for one-time permission before " +
                "running; if a tool comes back denied, don't retry it in the same turn."

        const val DEFAULT_SOUL = BASE_SOUL

        /**
         * Longest custom-instructions text the editor accepts. The soul is sent with every
         * message, so each ~4 characters cost about one token of the conversation length.
         */
        const val MAX_CUSTOM_CHARS = 1500

        /** The full soul for the user's own [extra] instructions: the built-in rules plus theirs. */
        fun compose(extra: String): String {
            val trimmed = extra.trim()
            return if (trimmed.isEmpty()) BASE_SOUL else "$BASE_SOUL\n\n$trimmed"
        }

        /**
         * The user-written part of a stored [soul]: everything after [BASE_SOUL]. Returns null for
         * a soul that does not start with the built-in rules (written by an older version of the
         * editor, which replaced them) — the caller treats the whole text as custom.
         */
        fun extraOf(soul: String): String? {
            val trimmed = soul.trim()
            if (!trimmed.startsWith(BASE_SOUL)) return null
            return trimmed.removePrefix(BASE_SOUL).trim()
        }

        val PRESETS = listOf(
            SoulPreset(
                name = "Default",
                prompt = DEFAULT_SOUL,
                description = "Balanced and helpful. “Done — alarm set for 7:00.”",
            ),
            SoulPreset(
                name = "Short & Direct",
                description = "Fewest words, no filler. “Alarm set, 7:00.”",
                prompt = BASE_SOUL + "\n\nStyle: answer in as few words as possible. " +
                    "No filler, no pleasantries, no restating the question.",
            ),
            SoulPreset(
                name = "Tutor",
                description = "Explains step by step, then checks you got it.",
                prompt = BASE_SOUL + "\n\nStyle: patient tutor. Explain step by step with " +
                    "simple examples, then ask one short question to check understanding.",
            ),
            SoulPreset(
                name = "Creative Writer",
                description = "Imaginative and vivid, still useful.",
                prompt = BASE_SOUL + "\n\nStyle: imaginative and vivid. Use playful language " +
                    "and strong imagery while staying useful.",
            ),
        )
    }
}
