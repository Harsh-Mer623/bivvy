package com.mcplocal.app

import android.app.Activity
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.StrictMode
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.google.ai.edge.litertlm.ToolProvider
import com.google.ai.edge.litertlm.tool
import com.mcplocal.app.actions.DeviceActions
import com.mcplocal.app.data.MemoryRepository
import com.mcplocal.app.data.SettingsStore
import com.mcplocal.app.data.SoulStore
import com.mcplocal.app.data.ToolApprovalStore
import com.mcplocal.app.heartbeat.HeartbeatWorker
import com.mcplocal.app.llm.LiteRtLmEngine
import com.mcplocal.app.llm.ModelMemoryPolicy
import com.mcplocal.app.llm.TrimAction
import com.mcplocal.app.mcp.McpManager
import com.mcplocal.app.mcp.McpServerStore
import com.mcplocal.app.mcp.interaction.McpInteractionBroker
import com.mcplocal.app.mcp.interaction.McpRequestCoordinator
import com.mcplocal.app.memory.MemoryToolSet
import com.mcplocal.app.model.ModelManager
import com.mcplocal.app.sandbox.LinuxSandbox
import com.mcplocal.app.tools.BuiltinDeviceToolSet
import com.mcplocal.app.tools.ScreenToolSet
import com.mcplocal.app.tools.WebToolSet
import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Single source of app-scoped dependencies. Hilt replaces this in a later
 * phase; until then the graph is small enough to stay explicit and honest.
 */
class McpLocalApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())

    /** Number of started activities; 0 means the UI is hidden. Main thread only. */
    private var startedActivities = 0

    private val unloadAfterGrace = Runnable { trimModel(ModelMemoryPolicy.MIN_IDLE_MS) }

    override fun onCreate() {
        super.onCreate()
        instance = this
        if (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) enableStrictModeLogging()
        registerActivityLifecycleCallbacks(visibilityTracker)
        // Disk/DB work (settings file, WorkManager's database) stays off the main thread.
        appScope.launch { syncHeartbeatSchedule() }
    }

    // ---- Memory ------------------------------------------------------------

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        val visible = startedActivities > 0
        when (ModelMemoryPolicy.decide(level, visible)) {
            TrimAction.UNLOAD_NOW -> trimModel(ModelMemoryPolicy.MIN_IDLE_MS)
            TrimAction.UNLOAD_AFTER_GRACE -> if (!visible) scheduleGraceUnload()
            TrimAction.NONE -> Unit
        }
    }

    override fun onLowMemory() {
        super.onLowMemory()
        trimModel(ModelMemoryPolicy.MIN_IDLE_MS)
    }

    private fun scheduleGraceUnload() {
        mainHandler.removeCallbacks(unloadAfterGrace)
        mainHandler.postDelayed(unloadAfterGrace, ModelMemoryPolicy.HIDDEN_GRACE_MS)
    }

    /** Unloads the model off the main thread, only if idle (see LiteRtLmEngine.unloadIfIdle). */
    private fun trimModel(minIdleMillis: Long) {
        // Never instantiate the engine just to trim it.
        if (!engineCreated) return
        appScope.launch { engine.unloadIfIdle(minIdleMillis) }
    }

    private val visibilityTracker = object : ActivityLifecycleCallbacks {
        override fun onActivityStarted(activity: Activity) {
            startedActivities++
            mainHandler.removeCallbacks(unloadAfterGrace)
        }

        override fun onActivityStopped(activity: Activity) {
            startedActivities = (startedActivities - 1).coerceAtLeast(0)
            // A rotation/recreate stops and restarts the activity; only a real background counts.
            if (startedActivities == 0 && !activity.isChangingConfigurations) scheduleGraceUnload()
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    /** Debug builds only: log (never crash on) main-thread disk access and leaked closeables. */
    private fun enableStrictModeLogging() {
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites().detectNetwork().penaltyLog().build(),
        )
        StrictMode.setVmPolicy(
            StrictMode.VmPolicy.Builder().detectLeakedClosableObjects().detectLeakedSqlLiteObjects().penaltyLog().build(),
        )
    }

    val modelManager: ModelManager by lazy { ModelManager(this) }

    val memoryRepository: MemoryRepository by lazy { MemoryRepository(this) }

    val soulStore: SoulStore by lazy { SoulStore(this) }


    val mcpServerStore: McpServerStore by lazy { McpServerStore(this) }

    val linuxSandbox: LinuxSandbox by lazy { LinuxSandbox(this) }

    /** Queues MCP server requests (sampling approval, elicitation forms) for the UI to show. */
    val mcpInteractionBroker: McpInteractionBroker by lazy { McpInteractionBroker() }

    val mcpManager: McpManager by lazy {
        McpManager(
            sandbox = linuxSandbox,
            requestHandler = McpRequestCoordinator(engine, mcpInteractionBroker, toolApprovalStore),
        )
    }

    val settingsStore: SettingsStore by lazy { SettingsStore(this) }

    val toolApprovalStore: ToolApprovalStore by lazy { ToolApprovalStore(this) }

    val deviceActions: DeviceActions by lazy { DeviceActions(this) }

    val screenToolSet: ScreenToolSet by lazy { ScreenToolSet() }

    /**
     * Client for the model's web tools. Redirects are followed by WebToolSet itself (so every hop
     * is checked against the private-network policy) and every phase has a timeout — the default
     * engine config has none, which let a stalled server hang a tool call (and the agent turn) forever.
     */
    private val webHttpClient: HttpClient by lazy {
        HttpClient {
            followRedirects = false
            expectSuccess = false
            install(HttpTimeout) {
                connectTimeoutMillis = 10_000
                socketTimeoutMillis = 15_000
                requestTimeoutMillis = 25_000
            }
        }
    }

    val webToolSet: WebToolSet by lazy { WebToolSet(settingsStore, webHttpClient) }

    /** Every compile-time-known tool, merged into one provider list for engine registration. */
    val builtinToolProviders: List<ToolProvider> by lazy {
        listOf(
            tool(MemoryToolSet(memoryRepository)),
            tool(BuiltinDeviceToolSet(deviceActions)),
            tool(webToolSet),
            tool(screenToolSet),
        )
    }

    @Volatile
    private var engineCreated = false

    val engine: LiteRtLmEngine by lazy { LiteRtLmEngine(cacheDir).also { engineCreated = true } }

    /**
     * Keeps WorkManager in step with the Settings toggle: the periodic job exists only while the
     * heartbeat is enabled, so a disabled heartbeat never wakes the app process every 30 minutes
     * just to return immediately. UPDATE (not KEEP) so a changed request definition reaches
     * existing installs.
     */
    private suspend fun syncHeartbeatSchedule() {
        val workManager = WorkManager.getInstance(this)
        settingsStore.settings.map { it.heartbeatEnabled }.distinctUntilChanged().collect { enabled ->
            try {
                if (enabled) {
                    val request = PeriodicWorkRequestBuilder<HeartbeatWorker>(
                        HEARTBEAT_INTERVAL_MINUTES, TimeUnit.MINUTES,
                        HEARTBEAT_FLEX_MINUTES, TimeUnit.MINUTES,
                    )
                        .setConstraints(Constraints.Builder().setRequiresBatteryNotLow(true).build())
                        .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                        .build()
                    workManager.enqueueUniquePeriodicWork(HEARTBEAT_WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
                } else {
                    workManager.cancelUniqueWork(HEARTBEAT_WORK)
                }
            } catch (t: Exception) {
                Log.w("McpLocalApp", "Could not update heartbeat schedule", t)
            }
        }
    }

    companion object {
        private const val HEARTBEAT_WORK = "heartbeat"
        private const val HEARTBEAT_INTERVAL_MINUTES = 60L
        private const val HEARTBEAT_FLEX_MINUTES = 20L

        /** Set in [onCreate]; UI layers read it to reach the dependency graph. */
        @Volatile
        var instance: McpLocalApp? = null
            private set
    }
}
