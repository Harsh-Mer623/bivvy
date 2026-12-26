package com.mcplocal.app.data

import android.content.Context
import android.util.Log
import com.google.gson.Gson
import com.mcplocal.app.llm.DEFAULT_MAX_CONTEXT_TOKENS
import java.io.File
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * User-editable app-wide settings.
 *
 * [contextTokens] is nullable rather than defaulting to
 * [DEFAULT_MAX_CONTEXT_TOKENS] directly: Gson deserializes this data class
 * by allocating it without calling the constructor, so a JSON blob saved
 * before this field existed would silently resolve a non-nullable `Int`
 * default to 0 (breaking generation entirely), not the Kotlin default.
 * `null` unambiguously means "unset, use the built-in default" — resolve
 * it with [resolvedContextTokens].
 *
 * [quietHoursStart]/[quietHoursEnd] are historically named but mean the hours
 * background check-ins are *allowed* to run (`start` inclusive, `end`
 * exclusive; see [isHourActive]). The names are kept so saved files still load.
 */
data class AppSettings(
    val webToolsEnabled: Boolean = false,
    val heartbeatEnabled: Boolean = true,
    val quietHoursStart: Int = 8,
    val quietHoursEnd: Int = 22,
    val contextTokens: Int? = null,
)

val AppSettings.resolvedContextTokens: Int
    get() = contextTokens?.takeIf { it >= MIN_CONTEXT_TOKENS } ?: DEFAULT_MAX_CONTEXT_TOKENS

/** Below this a conversation cannot even hold the tool descriptions; treat as "unset". */
const val MIN_CONTEXT_TOKENS = 1024

/**
 * True when [hour] (0–23) falls in the window [start] until [end]. Handles a
 * window that wraps past midnight (e.g. 22 → 6; an [end] of 0 or 24 means midnight) and treats
 * `start == end` as "all day" rather than "never", so a bad pick can't silently disable check-ins.
 * 0 → 24 is also all day. HeartbeatWorker must use this instead of `hour in start until end`.
 */
fun isHourActive(hour: Int, start: Int, end: Int): Boolean = when {
    start == end -> true
    start < end -> hour in start until end
    else -> hour >= start || hour < end
}

/** Clamps a possibly-corrupt saved value back into a usable shape. */
internal fun AppSettings.sanitized(): AppSettings {
    val s = quietHoursStart.coerceIn(0, 23)
    val e = quietHoursEnd.coerceIn(0, 24)
    return copy(
        quietHoursStart = s,
        quietHoursEnd = e,
        contextTokens = contextTokens?.takeIf { it >= MIN_CONTEXT_TOKENS },
    )
}

/** File-backed settings store (JSON in app-private storage), same pattern as [MemoryRepository]. */
class SettingsStore(context: Context) {

    private val file = File(context.filesDir, "settings.json")
    private val gson = Gson()
    private val lock = Any()

    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    init {
        synchronized(lock) { _settings.value = loadFromDisk() ?: AppSettings() }
    }

    /**
     * Atomically applies [transform] to the current settings. The in-memory value is
     * always updated; if the disk write fails (storage full) the app keeps working for
     * this session instead of crashing on a toggle.
     */
    fun update(transform: (AppSettings) -> AppSettings) = synchronized(lock) {
        val updated = transform(_settings.value).sanitized()
        _settings.value = updated
        try {
            val partial = File(file.parentFile, file.name + ".part")
            partial.writeText(gson.toJson(updated))
            if (!partial.renameTo(file)) {
                file.delete()
                check(partial.renameTo(file)) { "Could not persist settings" }
            }
        } catch (e: IOException) {
            Log.w(TAG, "Could not save settings", e)
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Could not save settings", e)
        }
    }

    /** Back to factory defaults (Settings → "Reset settings"). */
    fun reset() = update { AppSettings() }

    private fun loadFromDisk(): AppSettings? {
        if (!file.exists()) return null
        return try {
            gson.fromJson(file.readText(), AppSettings::class.java)?.sanitized()
        } catch (e: Exception) {
            // Corrupt JSON (JsonSyntaxException is not an IOException): keep the bad file
            // for inspection and start from defaults instead of crashing at launch.
            Log.e(TAG, "settings.json unreadable; using defaults", e)
            runCatching { file.renameTo(File(file.parentFile, file.name + ".corrupt")) }
            null
        }
    }

    private companion object {
        const val TAG = "SettingsStore"
    }
}
