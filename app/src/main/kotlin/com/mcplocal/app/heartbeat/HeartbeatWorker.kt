package com.mcplocal.app.heartbeat

import android.content.Context
import android.os.PowerManager
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.mcplocal.app.McpLocalApp
import com.mcplocal.app.actions.Notifications
import com.mcplocal.app.data.isHourActive
import java.util.Calendar
import kotlinx.coroutines.flow.first

/**
 * Periodic self-check (architecture doc §3.6). Runs independent checks and
 * posts one low-priority notification only if any of them found something.
 * Never triggers a cold model load, never touches the live chat conversation.
 *
 * Window check: [com.mcplocal.app.data.isHourActive] (handles overnight windows).
 * Scheduling lives in `McpLocalApp.syncHeartbeatSchedule`: hourly with a flex
 * window, battery-not-low, and only while the Settings toggle is on.
 */
class HeartbeatWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val app = McpLocalApp.instance ?: return Result.success()
        val settings = app.settingsStore.settings.first()
        if (!settings.heartbeatEnabled) return Result.success()
        if (!isHourActive(Calendar.getInstance().get(Calendar.HOUR_OF_DAY), settings.quietHoursStart, settings.quietHoursEnd)) {
            return Result.success()
        }
        if (isBatterySaverOn(app)) return Result.success()

        val findings = listOfNotNull(
            reviewMemories(app.memoryRepository.memories.first()),
            checkServerHealth(app.mcpManager.states.first()),
            if (MODEL_SELF_CHECK_ENABLED) modelSelfCheckIfWarm(app) else null,
        )
        if (findings.isEmpty()) return Result.success()

        val text = findings.joinToString(" · ")
        val prefs = applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (isDuplicateRecentFinding(
                lastHash = prefs.getInt(KEY_HASH, 0),
                lastAt = prefs.getLong(KEY_AT, 0L),
                text = text,
                now = System.currentTimeMillis(),
            )
        ) {
            return Result.success()
        }
        if (Notifications.post(app, title = "Assistant check-in", text = text, channel = Notifications.Channel.HEARTBEAT)) {
            prefs.edit().putInt(KEY_HASH, text.hashCode()).putLong(KEY_AT, System.currentTimeMillis()).apply()
        }
        return Result.success()
    }

    /**
     * Runs the self-check via [com.mcplocal.app.llm.LlmEngine.runIsolatedPrompt],
     * never `generate()` — that streams into the live chat `Conversation`, which
     * would inject this unrelated prompt into the user's actual conversation
     * history and could race with an in-flight chat turn. Returns null (skips) when
     * the engine is busy or not loaded.
     */
    private suspend fun modelSelfCheckIfWarm(app: McpLocalApp): String? {
        if (!app.engine.isLoaded) return null
        return try {
            val prompt = "In one short sentence, is there anything time-sensitive I should know about right now? " +
                "If nothing, reply exactly: nothing."
            val text = app.engine.runIsolatedPrompt(prompt)?.trim()
            if (text.isNullOrBlank() || text.trimEnd('.').equals("nothing", ignoreCase = true)) null else text
        } catch (t: Exception) {
            // Best-effort: a failed self-check must never fail the whole worker.
            null
        }
    }

    private fun isBatterySaverOn(context: Context): Boolean {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        return powerManager?.isPowerSaveMode == true
    }

    private companion object {
        const val PREFS = "heartbeat_state"
        const val KEY_HASH = "last_hash"
        const val KEY_AT = "last_at"

        /**
         * Off on purpose. The isolated prompt has no system prompt, memories, calendar or tools,
         * so a 2B model asked "anything time-sensitive?" can only make something up — and then
         * the app pushes that invention as a notification. Turn it back on only when the prompt
         * is given real context to look at.
         */
        const val MODEL_SELF_CHECK_ENABLED = false
    }
}

/** The same finding is not re-notified within [windowMs] (default 12 h). */
internal fun isDuplicateRecentFinding(
    lastHash: Int,
    lastAt: Long,
    text: String,
    now: Long,
    windowMs: Long = 12 * 60 * 60 * 1000L,
): Boolean = lastHash == text.hashCode() && now - lastAt in 0 until windowMs
