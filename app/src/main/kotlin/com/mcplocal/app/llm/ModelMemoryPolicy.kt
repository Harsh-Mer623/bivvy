package com.mcplocal.app.llm

import android.content.ComponentCallbacks2

/** What to do with the loaded model when the system reports memory pressure. */
internal enum class TrimAction {
    NONE,

    /** Unload as soon as the engine is idle. */
    UNLOAD_NOW,

    /** Keep it for a while (the user may come right back), then unload if still hidden and idle. */
    UNLOAD_AFTER_GRACE,
}

/**
 * onTrimMemory policy for a 2-3 GB on-device model (Android 14+ only delivers the
 * UI_HIDDEN and RUNNING_* levels to apps, so those are what matter):
 *
 * - visible app, RUNNING_CRITICAL: free the model if idle — a reload costs the user ~15 s once,
 *   being killed costs the whole session;
 * - hidden app, RUNNING_CRITICAL or worse: unload now;
 * - hidden app otherwise (UI_HIDDEN, RUNNING_MODERATE/LOW): keep warm for a grace period.
 */
internal object ModelMemoryPolicy {

    fun decide(level: Int, uiVisible: Boolean): TrimAction = when {
        level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> TrimAction.UNLOAD_NOW
        level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL && level < ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN ->
            TrimAction.UNLOAD_NOW

        level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> TrimAction.UNLOAD_AFTER_GRACE
        !uiVisible && level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE -> TrimAction.UNLOAD_AFTER_GRACE
        else -> TrimAction.NONE
    }

    /** Hidden this long with an idle model → unload even without a pressure signal. */
    const val HIDDEN_GRACE_MS = 30 * 60 * 1000L

    /** A model used within this window is never trimmed (a turn may be mid-tool-call). */
    const val MIN_IDLE_MS = 2 * 60 * 1000L
}
