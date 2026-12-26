package com.mcplocal.app.ui.models

import android.app.ActivityManager
import android.os.StatFs
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.mcplocal.app.McpLocalApp
import com.mcplocal.app.data.DownloadCompleted
import com.mcplocal.app.data.DownloadProgress
import com.mcplocal.app.data.HfModelFile
import com.mcplocal.app.data.HfRepoRef
import com.mcplocal.app.data.HuggingFaceRepository
import com.mcplocal.app.data.TokenStore
import com.mcplocal.app.data.friendlyDownloadError
import com.mcplocal.app.data.isOfflineFailure
import com.mcplocal.app.data.parseHuggingFaceInput
import com.mcplocal.app.model.CatalogModel
import com.mcplocal.app.model.MODEL_CATALOG
import com.mcplocal.app.model.formatBytes
import com.mcplocal.app.model.humanModelName
import com.mcplocal.app.model.isAndroidSuitableModelFile
import com.mcplocal.app.model.pickBestFile
import com.mcplocal.app.model.recommendedModel
import com.mcplocal.app.util.DownloadKeepAlive
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A download currently running, rendered as a progress row. */
data class ActiveDownload(
    val repoId: String,
    val fileName: String,
    val receivedBytes: Long,
    val totalBytes: Long,
) {
    val fraction: Float
        get() = if (totalBytes > 0) receivedBytes.toFloat() / totalBytes else 0f
}

/** The "use your own model" form: what was typed, and what Hugging Face answered. */
data class CustomRepoState(
    val input: String = "",
    val loading: Boolean = false,
    val ref: HfRepoRef? = null,
    val files: List<HfModelFile>? = null,
    val error: String? = null,
)

/** Result of checking the saved token against Hugging Face. */
data class TokenStatus(val text: String, val ok: Boolean)

/** Progress of asking Hugging Face what files the catalog repos currently hold. */
sealed interface CatalogLoad {
    data object Loading : CatalogLoad
    data object Ready : CatalogLoad

    /** Nothing could be reached because the phone has no connection. */
    data object Offline : CatalogLoad

    /** Some other failure; [message] is already human. */
    data class Failed(val message: String) : CatalogLoad
}

/** A download that failed and can be tried again (a partial file, if any, is resumed). */
data class FailedDownload(val repoId: String, val file: HfModelFile, val revision: String)

/** Everything the Models tab renders. */
data class ModelsUiState(
    val token: String = "",
    val tokenStatus: TokenStatus? = null,
    val custom: CustomRepoState = CustomRepoState(),
    val downloadedModels: List<File> = emptyList(),
    /** `nameWithoutExtension` of the model the engine has loaded, if any. */
    val loadedName: String? = null,
    /** Model the user just asked to run that the engine hasn't finished loading yet (shows "Loading…"). */
    val loadingName: String? = null,
    val totalRamBytes: Long = 0L,
    val catalogLoad: CatalogLoad = CatalogLoad.Loading,
    /** Suitable Android files per catalog repo, from the live HF listing. */
    val repoFiles: Map<String, List<HfModelFile>> = emptyMap(),
    /** Catalog repo whose file is being looked up right before a download starts. */
    val startingRepo: String? = null,
    /** Interrupted downloads that can be resumed: file name -> bytes already on disk. */
    val partials: Map<String, Long> = emptyMap(),
    val activeDownload: ActiveDownload? = null,
    val error: String? = null,
    val failedDownload: FailedDownload? = null,
    /** Neutral, dismissible info (e.g. "X is ready"). */
    val notice: String? = null,
) {
    /** The file we would download for [model], once the listing has told us. */
    fun bestFileFor(model: CatalogModel): HfModelFile? = repoFiles[model.repoId]?.let(::pickBestFile)

    /** File name -> size Hugging Face reports, for the integrity check. */
    val remoteSizes: Map<String, Long>
        get() = repoFiles.values.flatten().associate { it.fileName to it.sizeBytes }
}

/**
 * Owns the model catalog, downloads, deletion, and the HF token.
 *
 * Lives in the activity's ViewModelStore, so a running download survives rotation and tab
 * switches, and a foreground service ([DownloadKeepAlive]) keeps the process alive while the
 * user is in another app. If the process is killed anyway, the `.part` file is kept so the
 * next attempt resumes instead of starting over.
 *
 * @param onModelReady invoked after a "Use" tap, or after a first download, so the
 *   chat layer can (re)load the engine with that file.
 */
class ModelsViewModel(
    private val repository: HuggingFaceRepository,
    private val tokenStore: TokenStore,
    private val modelsDir: File,
    private val listDownloaded: () -> List<File>,
    private val deleteModel: (File) -> Boolean,
    private val onModelReady: (File) -> Unit,
    private val totalRamBytes: Long = 0L,
    private val loadedModelName: () -> String? = { null },
    private val catalog: List<CatalogModel> = MODEL_CATALOG,
    /** Called (from the user's tap) when a download begins; keeps the process alive in the background. */
    private val onDownloadStarted: () -> Unit = {},
    /** Called exactly once when that download ends, however it ends. */
    private val onDownloadEnded: () -> Unit = {},
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        ModelsUiState(token = tokenStore.token, totalRamBytes = totalRamBytes),
    )
    val uiState: StateFlow<ModelsUiState> = _uiState.asStateFlow()

    private var downloadJob: Job? = null
    private var catalogJob: Job? = null
    private var loadingSinceMs = 0L

    init {
        refresh()
    }

    /** Re-reads what is on the phone and which model is running; retries the catalog if it never loaded. */
    fun refresh() {
        _uiState.update {
            it.copy(
                downloadedModels = listDownloaded(),
                loadedName = loadedModelName(),
                partials = readPartials(),
            )
        }
        if (_uiState.value.catalogLoad != CatalogLoad.Ready) loadCatalog()
    }

    /** Cheap poll while the tab is open: the engine finishes loading a model some time after "Use". */
    fun refreshLoaded() {
        val name = loadedModelName()
        val current = _uiState.value
        val stillLoading = current.loadingName != null && name != current.loadingName &&
            System.currentTimeMillis() - loadingSinceMs < LOADING_TIMEOUT_MS
        val loading = if (stillLoading) current.loadingName else null
        if (name != current.loadedName || loading != current.loadingName) {
            _uiState.update { it.copy(loadedName = name, loadingName = loading) }
        }
    }

    private fun markLoading(file: File) {
        loadingSinceMs = System.currentTimeMillis()
        _uiState.update { it.copy(loadingName = file.nameWithoutExtension) }
    }

    /** Looks up every catalog repo's real files and sizes. Safe to call repeatedly. */
    fun loadCatalog() {
        if (catalogJob?.isActive == true) return
        _uiState.update { it.copy(catalogLoad = CatalogLoad.Loading) }
        catalogJob = viewModelScope.launch {
            val results = catalog.map { model ->
                async {
                    model.repoId to runCatching { repository.listModelFiles(model.repoId) }
                }
            }.awaitAll()
            val ok = results.mapNotNull { (id, r) -> r.getOrNull()?.let { id to it.filter { f -> isAndroidSuitableModelFile(f.fileName) } } }.toMap()
            val failure = results.firstNotNullOfOrNull { it.second.exceptionOrNull() }
            _uiState.update {
                it.copy(
                    repoFiles = it.repoFiles + ok,
                    catalogLoad = when {
                        ok.isNotEmpty() || failure == null -> CatalogLoad.Ready
                        isOfflineFailure(failure) -> CatalogLoad.Offline
                        else -> CatalogLoad.Failed(friendlyDownloadError(failure))
                    },
                )
            }
        }
    }

    fun saveToken(token: String) {
        val clean = token.trim()
        tokenStore.token = clean
        _uiState.update { it.copy(token = clean, tokenStatus = null) }
        if (clean.isEmpty()) return
        // Tell the user right away whether Hugging Face accepts it, instead of failing later on a download.
        viewModelScope.launch {
            val status = runCatching { repository.verifyToken() }
                .fold(
                    onSuccess = { name -> TokenStatus("Signed in as $name", ok = true) },
                    onFailure = { t -> TokenStatus(friendlyDownloadError(t), ok = false) },
                )
            _uiState.update { if (it.token == clean) it.copy(tokenStatus = status) else it }
        }
    }

    fun setCustomInput(text: String) {
        _uiState.update { it.copy(custom = it.custom.copy(input = text, error = null)) }
    }

    /** Looks up the repo behind the pasted link/name and lists every model file in it. */
    fun findCustomFiles() {
        val input = _uiState.value.custom.input
        val ref = parseHuggingFaceInput(input)
        if (ref == null) {
            _uiState.update {
                it.copy(
                    custom = it.custom.copy(
                        files = null,
                        ref = null,
                        error = "That doesn't look like a Hugging Face model. Paste a link like " +
                            "huggingface.co/owner/model, or just owner/model.",
                    ),
                )
            }
            return
        }
        _uiState.update { it.copy(custom = it.custom.copy(loading = true, ref = ref, files = null, error = null)) }
        viewModelScope.launch {
            runCatching { repository.listModelFiles(ref.repoId, ref.revision, recursive = true) }
                .onSuccess { files ->
                    // A link to one file puts that file first; everything else stays available.
                    val ordered = files.sortedByDescending { it.path == ref.filePath }
                    _uiState.update {
                        it.copy(
                            custom = it.custom.copy(
                                loading = false,
                                files = ordered,
                                error = if (ordered.isEmpty()) {
                                    "No .litertlm model files in ${ref.repoId}. This app runs LiteRT-LM (.litertlm) models only."
                                } else null,
                            ),
                        )
                    }
                }
                .onFailure { t ->
                    _uiState.update {
                        it.copy(custom = it.custom.copy(loading = false, files = null, error = friendlyDownloadError(t)))
                    }
                }
        }
    }

    fun downloadCustom(file: HfModelFile) {
        val ref = _uiState.value.custom.ref ?: return
        startDownload(ref.repoId, file, ref.revision)
    }

    /**
     * One tap from the catalog: picks the right file itself (see [pickBestFile]) and downloads it.
     * If the listing hasn't arrived yet, fetches it first.
     */
    fun downloadCatalog(model: CatalogModel) {
        val state = _uiState.value
        if (state.activeDownload != null || state.startingRepo != null) return
        state.bestFileFor(model)?.let { startDownload(model.repoId, it, HfRepoRef.DEFAULT_REVISION); return }
        _uiState.update { it.copy(startingRepo = model.repoId, error = null, failedDownload = null) }
        viewModelScope.launch {
            runCatching { repository.listModelFiles(model.repoId) }
                .onSuccess { files ->
                    val usable = files.filter { isAndroidSuitableModelFile(it.fileName) }
                    val best = pickBestFile(usable)
                    _uiState.update { it.copy(startingRepo = null, repoFiles = it.repoFiles + (model.repoId to usable)) }
                    if (best == null) {
                        _uiState.update { it.copy(error = "${model.displayName} has no file that runs on this phone right now.") }
                    } else {
                        startDownload(model.repoId, best, HfRepoRef.DEFAULT_REVISION)
                    }
                }
                .onFailure { t ->
                    _uiState.update { it.copy(startingRepo = null, error = friendlyDownloadError(t)) }
                }
        }
    }

    private fun startDownload(repoId: String, file: HfModelFile, revision: String) {
        if (_uiState.value.activeDownload != null) return
        val alreadyOnDisk = partialBytes(file.fileName)
        val storageProblem = checkFreeStorage(file.sizeBytes - alreadyOnDisk)
        if (storageProblem != null) {
            _uiState.update { it.copy(error = storageProblem, failedDownload = null) }
            return
        }
        _uiState.update {
            it.copy(
                activeDownload = ActiveDownload(repoId, file.fileName, alreadyOnDisk, file.sizeBytes),
                error = null,
                notice = null,
                failedDownload = null,
            )
        }
        onDownloadStarted()
        downloadJob = viewModelScope.launch {
            try {
                repository.download(repoId, file, modelsDir, revision).collect { event ->
                    when (event) {
                        is DownloadProgress -> _uiState.update { state ->
                            state.activeDownload?.copy(
                                receivedBytes = event.receivedBytes,
                                totalBytes = event.totalBytes,
                            )?.let { active -> state.copy(activeDownload = active) } ?: state
                        }

                        is DownloadCompleted -> onDownloadFinished(event.file)
                    }
                }
            } catch (cancelled: CancellationException) {
                // User cancel is cleaned up in cancelDownload(); a cleared ViewModel keeps the .part to resume.
                throw cancelled
            } catch (t: Throwable) {
                _uiState.update {
                    it.copy(
                        activeDownload = null,
                        partials = readPartials(),
                        error = friendlyDownloadError(t),
                        failedDownload = FailedDownload(repoId, file, revision),
                    )
                }
            } finally {
                onDownloadEnded()
            }
        }
    }

    private fun onDownloadFinished(file: File) {
        val hadModel = loadedModelName() != null
        _uiState.update {
            it.copy(
                activeDownload = null,
                downloadedModels = listDownloaded(),
                partials = readPartials(),
                notice = if (hadModel) "${humanModelName(file.name)} is ready. Tap Use to switch to it." else null,
            )
        }
        // First model: start it automatically. With one already running, don't yank the user away from their chat.
        if (!hadModel) {
            markLoading(file)
            onModelReady(file)
        }
    }

    /** Tries the last failed download again; a leftover partial file is continued, not restarted. */
    fun retryDownload() {
        val failed = _uiState.value.failedDownload ?: return
        startDownload(failed.repoId, failed.file, failed.revision)
    }

    /** Stops the running download and discards what was fetched so far. */
    fun cancelDownload() {
        val job = downloadJob ?: return
        val active = _uiState.value.activeDownload
        downloadJob = null
        viewModelScope.launch {
            job.cancelAndJoin()
            if (active != null) File(modelsDir, active.fileName + ".part").delete()
            _uiState.update { it.copy(activeDownload = null, partials = readPartials()) }
        }
    }

    fun delete(file: File) {
        deleteModel(file)
        refresh()
    }

    fun useModel(file: File) {
        markLoading(file)
        onModelReady(file)
    }

    fun dismissError() = _uiState.update { it.copy(error = null, failedDownload = null) }

    fun dismissNotice() = _uiState.update { it.copy(notice = null) }

    /** The headline pick for this phone's memory. */
    fun recommended(): CatalogModel = recommendedModel(totalRamBytes, catalog)

    private fun partialBytes(fileName: String): Long = File(modelsDir, "$fileName.part").takeIf { it.exists() }?.length() ?: 0L

    private fun readPartials(): Map<String, Long> =
        modelsDir.listFiles { f -> f.name.endsWith(".litertlm.part") && f.length() > 0 }
            ?.associate { it.name.removeSuffix(".part") to it.length() }
            ?: emptyMap()

    /**
     * Returns a human-readable problem when the phone cannot fit [remainingBytes] more
     * (plus headroom for the OS and app data), or null when there is enough space.
     */
    private fun checkFreeStorage(remainingBytes: Long): String? {
        val available = StatFs(modelsDir.path).availableBytes
        val required = remainingBytes.coerceAtLeast(0) + STORAGE_HEADROOM_BYTES
        if (available >= required) return null
        return "Not enough storage. This needs ${formatBytes(required)} free and the phone has ${formatBytes(available)}. " +
            "Delete a model or some files and try again."
    }

    companion object {
        /** Headroom for app data and OS sanity. */
        private const val STORAGE_HEADROOM_BYTES = 512L * 1024 * 1024

        /** How long "Loading…" can show before we stop trusting it (a failed load never sets the name). */
        private const val LOADING_TIMEOUT_MS = 90_000L

        /**
         * Factory wiring the ViewModel to the app-scoped dependency graph.
         * [onModelReady] is invoked after "Use" (or a first download) so the caller (the
         * activity) can hand the file to the chat layer for engine loading.
         */
        fun factory(onModelReady: (File) -> Unit): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    val app = McpLocalApp.instance
                        ?: error("ModelsViewModel created before Application initialized")
                    val tokenStore = TokenStore(app)
                    val modelManager = app.modelManager
                    val memory = ActivityManager.MemoryInfo()
                    app.getSystemService(ActivityManager::class.java)?.getMemoryInfo(memory)
                    return ModelsViewModel(
                        repository = HuggingFaceRepository(tokenProvider = { tokenStore.token }),
                        tokenStore = tokenStore,
                        modelsDir = modelManager.targetDir(),
                        listDownloaded = modelManager::downloadedModels,
                        deleteModel = modelManager::delete,
                        onModelReady = onModelReady,
                        totalRamBytes = memory.totalMem,
                        loadedModelName = { app.engine.loadedModelName },
                        onDownloadStarted = { DownloadKeepAlive.acquire(app) },
                        onDownloadEnded = { DownloadKeepAlive.release(app) },
                    ) as T
                }
            }
    }
}
