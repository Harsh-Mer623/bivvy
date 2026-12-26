package com.mcplocal.app.ui.models

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.focus.FocusManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mcplocal.app.data.HfModelFile
import com.mcplocal.app.model.CatalogModel
import com.mcplocal.app.model.CatalogModelState
import com.mcplocal.app.model.MODEL_CATALOG
import com.mcplocal.app.model.ModelFit
import com.mcplocal.app.model.catalogMatchFor
import com.mcplocal.app.model.catalogModelState
import com.mcplocal.app.model.formatBytes
import com.mcplocal.app.model.humanModelName
import com.mcplocal.app.model.isAndroidSuitableModelFile
import com.mcplocal.app.model.isLikelyIncomplete
import com.mcplocal.app.model.isUpgradeFor
import com.mcplocal.app.model.modelBuildNote
import com.mcplocal.app.model.modelFit
import com.mcplocal.app.model.ramGb
import com.mcplocal.app.ui.components.AppCard
import com.mcplocal.app.ui.components.ConfirmDialog
import com.mcplocal.app.ui.components.Expandable
import com.mcplocal.app.ui.components.IconTile
import com.mcplocal.app.ui.components.InlineNotice
import com.mcplocal.app.ui.components.PrimaryButton
import com.mcplocal.app.ui.components.QuietButton
import com.mcplocal.app.ui.components.ScreenHeader
import com.mcplocal.app.ui.components.SecondaryButton
import com.mcplocal.app.ui.components.SectionHeader
import com.mcplocal.app.ui.components.StatusPill
import com.mcplocal.app.ui.components.Tone
import com.mcplocal.app.ui.theme.AppSpacing
import com.mcplocal.app.ui.theme.LocalReducedMotion
import com.mcplocal.app.ui.theme.Springs
import com.mcplocal.app.ui.theme.extras
import java.io.File
import java.util.Locale
import kotlinx.coroutines.delay

/**
 * Models tab. Reads top to bottom as three questions:
 * 1. What is on my phone, and which one is in use?  -> "On this phone"
 * 2. If I have none, which one should I get?        -> one recommended card, one button
 * 3. Do I want something else?                       -> "More models", "Use your own model" (both collapsed)
 *
 * @param onImportModel opens the system file picker for a `.litertlm` file; when null the
 *   "Import a file" action is not shown.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ModelsScreen(
    viewModel: ModelsViewModel,
    modifier: Modifier = Modifier,
    onImportModel: (() -> Unit)? = null,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val reduced = LocalReducedMotion.current
    var pendingDelete by remember { mutableStateOf<File?>(null) }
    var moreOpen by rememberSaveable { mutableStateOf(false) }
    var customOpen by rememberSaveable { mutableStateOf(false) }
    var confirmCancel by rememberSaveable { mutableStateOf(false) }

    // Models can arrive from elsewhere (an import from the Chat tab) and the engine finishes
    // loading a while after "Use": re-read on entry, then poll cheaply while this tab is open.
    LaunchedEffect(Unit) {
        viewModel.refresh()
        while (true) {
            delay(1_500)
            viewModel.refreshLoaded()
        }
    }

    val download = state.activeDownload
    val usable = state.downloadedModels.filter { isAndroidSuitableModelFile(it.name) }
    val recommended = remember(state.totalRamBytes) { viewModel.recommended() }
    // The headline card is for people with nothing to run; once a model works, it steps aside.
    val showHero = usable.isEmpty()
    val moreModels = MODEL_CATALOG.filter { !(showHero && it.repoId == recommended.repoId) }
    val sortedDownloads = state.downloadedModels.sortedByDescending { it.nameWithoutExtension == state.loadedName }

    // Centred and capped so tablets and unfolded phones don't stretch cards edge to edge.
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
    LazyColumn(
        modifier = Modifier.fillMaxHeight().widthIn(max = 720.dp),
        contentPadding = PaddingValues(bottom = AppSpacing.xxl),
    ) {
        item(key = "header") {
            ScreenHeader(title = "Models", subtitle = "Download once. Runs on this phone, offline.")
        }

        if (download != null) {
            // Opaque backing so rows scrolling underneath never show through the gaps around the card.
            stickyHeader(key = "download") {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(horizontal = AppSpacing.md, vertical = AppSpacing.sm),
                ) {
                    DownloadCard(download = download, onCancel = { confirmCancel = true })
                }
            }
        }

        state.error?.let { error ->
            item(key = "error") {
                val resumable = state.failedDownload?.let { state.partials.containsKey(it.file.fileName) } == true
                InlineNotice(
                    text = error,
                    tone = Tone.Negative,
                    actionLabel = if (state.failedDownload != null) (if (resumable) "Resume" else "Retry") else null,
                    onAction = if (state.failedDownload != null) viewModel::retryDownload else null,
                    onDismiss = viewModel::dismissError,
                    modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = AppSpacing.sm),
                )
            }
        }
        state.notice?.let { notice ->
            item(key = "notice") {
                InlineNotice(
                    text = notice,
                    tone = Tone.Positive,
                    onDismiss = viewModel::dismissNotice,
                    modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = AppSpacing.sm),
                )
            }
        }
        when (val load = state.catalogLoad) {
            CatalogLoad.Offline -> item(key = "offline") {
                InlineNotice(
                    text = "You're offline. Models on this phone still work; downloading needs a connection.",
                    tone = Tone.Warning,
                    actionLabel = "Retry",
                    onAction = viewModel::loadCatalog,
                    modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = AppSpacing.sm),
                )
            }

            is CatalogLoad.Failed -> item(key = "catalogFailed") {
                InlineNotice(
                    text = load.message,
                    tone = Tone.Warning,
                    actionLabel = "Retry",
                    onAction = viewModel::loadCatalog,
                    modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = AppSpacing.sm),
                )
            }

            else -> Unit
        }

        // 1 ─ What is on the phone
        item(key = "onPhoneHeader") { SectionHeader("On this phone") }
        if (sortedDownloads.isEmpty()) {
            item(key = "onPhoneEmpty") {
                Text(
                    "No model yet. A model is the AI itself: one file that lives on your phone and answers offline.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = AppSpacing.md + AppSpacing.xs).padding(bottom = AppSpacing.sm),
                )
            }
        } else {
            items(sortedDownloads, key = { "local:${it.name}" }) { file ->
                DownloadedModelCard(
                    file = file,
                    loaded = file.nameWithoutExtension == state.loadedName,
                    loading = file.nameWithoutExtension == state.loadingName,
                    incomplete = isLikelyIncomplete(file, state.remoteSizes),
                    onUse = { viewModel.useModel(file) },
                    onDelete = { pendingDelete = file },
                    modifier = Modifier
                        .padding(horizontal = AppSpacing.md)
                        .padding(bottom = AppSpacing.sm)
                        .animateItem(
                            fadeInSpec = if (reduced) null else Springs.effect<Float>(),
                            placementSpec = if (reduced) null else Springs.offset,
                            fadeOutSpec = if (reduced) null else Springs.exit<Float>(),
                        ),
                )
            }
        }

        // 2 ─ The one model to get
        if (showHero) {
            item(key = "heroHeader") { SectionHeader("Recommended for this phone") }
            item(key = "hero") {
                RecommendedCard(
                    model = recommended,
                    state = state,
                    onDownload = { viewModel.downloadCatalog(recommended) },
                    modifier = Modifier.padding(horizontal = AppSpacing.md).padding(bottom = AppSpacing.sm),
                )
            }
        }

        // 3 ─ Everything else, out of the way
        item(key = "moreHeader") {
            DisclosureRow(
                title = if (showHero) "More models" else "Get another model",
                subtitle = "${moreModels.size} to choose from",
                icon = Icons.Outlined.CloudDownload,
                expanded = moreOpen,
                onToggle = { moreOpen = !moreOpen },
                modifier = Modifier.padding(horizontal = AppSpacing.md).padding(top = AppSpacing.lg),
            )
        }
        item(key = "moreBody") {
            Expandable(moreOpen) {
                Column(
                    Modifier.padding(horizontal = AppSpacing.md).padding(top = AppSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
                ) {
                    moreModels.forEach { model ->
                        CatalogRow(
                            model = model,
                            state = state,
                            onDownload = { viewModel.downloadCatalog(model) },
                            onUse = { file -> viewModel.useModel(file) },
                        )
                    }
                }
            }
        }

        item(key = "customHeader") {
            DisclosureRow(
                title = "Use your own model",
                subtitle = "A file from this phone, or a link from Hugging Face",
                icon = Icons.Outlined.Tune,
                expanded = customOpen,
                onToggle = { customOpen = !customOpen },
                modifier = Modifier.padding(horizontal = AppSpacing.md).padding(top = AppSpacing.sm),
            )
        }
        item(key = "custom") {
            Expandable(customOpen) {
                CustomModelCard(
                    state = state.custom,
                    token = state.token,
                    tokenStatus = state.tokenStatus,
                    anotherDownloadRunning = download != null,
                    onPhone = state.downloadedModels.map { it.name }.toSet(),
                    onImportModel = onImportModel,
                    onInput = viewModel::setCustomInput,
                    onFind = viewModel::findCustomFiles,
                    onDownload = viewModel::downloadCustom,
                    onSaveToken = viewModel::saveToken,
                    modifier = Modifier.padding(horizontal = AppSpacing.md).padding(top = AppSpacing.sm),
                )
            }
        }
    }
    }

    if (confirmCancel && download != null) {
        ConfirmDialog(
            title = "Stop this download?",
            text = "What's downloaded so far (${formatBytes(download.receivedBytes)}) will be discarded and you'd start over next time.",
            confirmLabel = "Stop download",
            destructive = true,
            onConfirm = {
                viewModel.cancelDownload()
                confirmCancel = false
            },
            onDismiss = { confirmCancel = false },
        )
    } else if (confirmCancel) {
        confirmCancel = false
    }

    pendingDelete?.let { file ->
        val inUse = file.nameWithoutExtension == state.loadedName
        ConfirmDialog(
            title = "Delete ${humanModelName(file.name)}?",
            text = "Frees ${formatBytes(file.length())}. Your chats are kept. You'd need to download it again to use it." +
                if (inUse) " It's the model in use right now, so Chat will have no model until you pick another." else "",
            confirmLabel = "Delete",
            destructive = true,
            onConfirm = {
                viewModel.delete(file)
                pendingDelete = null
            },
            onDismiss = { pendingDelete = null },
        )
    }
}

// ─── Active download ─────────────────────────────────────────────────────────

@Composable
private fun DownloadCard(download: ActiveDownload, onCancel: () -> Unit) {
    val reduced = LocalReducedMotion.current
    val target = download.fraction.coerceIn(0f, 1f)
    val progress by animateFloatAsState(
        targetValue = target,
        animationSpec = if (reduced) snap<Float>() else Springs.effect<Float>(),
        label = "downloadProgress",
    )
    val name = humanModelName(download.fileName)
    val percent = (target * 100).toInt()
    // Screen readers hear 10% steps only, so a fast download doesn't chatter.
    val spoken = "Downloading $name, ${(percent / 10) * 10} percent, ${formatBytes(download.receivedBytes)} of ${formatBytes(download.totalBytes)}"
    val compact = LocalDensity.current.fontScale > 1.3f || LocalConfiguration.current.screenHeightDp < 480

    AppCard(Modifier.fillMaxWidth(), containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(
            Modifier
                .padding(AppSpacing.md)
                .semantics(mergeDescendants = false) {
                    contentDescription = spoken
                    liveRegion = LiveRegionMode.Polite
                },
            verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        ) {
            if (compact) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "$name · $percent%",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    QuietButton(text = "Stop", onClick = onCancel, modifier = Modifier)
                }
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(6.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Downloading $name",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(AppSpacing.sm))
                    Text("$percent%", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                }
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth().height(8.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${formatBytes(download.receivedBytes)} of ${formatBytes(download.totalBytes)}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    QuietButton(text = "Stop", onClick = onCancel, modifier = Modifier)
                }
                Text(
                    "You can use other apps while this downloads. If it stops, it picks up where it left off.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

// ─── On this phone ───────────────────────────────────────────────────────────

@Composable
private fun DownloadedModelCard(
    file: File,
    loaded: Boolean,
    loading: Boolean,
    incomplete: Boolean,
    onUse: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val suitable = isAndroidSuitableModelFile(file.name)
    val name = humanModelName(file.name)
    AppCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(AppSpacing.md), verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(Icons.Outlined.Memory, accent = loaded)
                Spacer(Modifier.width(AppSpacing.md))
                Column(Modifier.weight(1f)) {
                    Text(
                        name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
                        modifier = Modifier.padding(top = AppSpacing.xs),
                    ) {
                        Text(
                            listOfNotNull(formatBytes(file.length()), modelBuildNote(file.name).takeIf { suitable }).joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (loaded) StatusPill("In use", tone = Tone.Positive)
                        else if (loading) StatusPill("Loading…", tone = Tone.Warning)
                    }
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                    Icon(
                        Icons.Outlined.DeleteOutline,
                        contentDescription = "Delete $name",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            when {
                !suitable -> InlineNotice(
                    text = "This file is for a different device and won't run here. Delete it.",
                    tone = Tone.Warning,
                )

                incomplete -> InlineNotice(
                    text = "This file looks incomplete, so it may not load. Delete it and download it again.",
                    tone = Tone.Warning,
                )
            }
            if (!loaded && !loading) {
                val canUse = suitable && !incomplete
                // Tonal, not filled: with several models on the phone, a filled accent per card shouts.
                SecondaryButton(
                    text = "Use this model",
                    onClick = onUse,
                    icon = Icons.Outlined.PlayArrow,
                    enabled = canUse,
                    modifier = Modifier.fillMaxWidth().semantics {
                        if (!canUse) stateDescription = if (!suitable) "Unavailable: this file won't run on this phone" else "Unavailable: this file looks incomplete"
                    },
                )
            }
        }
    }
}

// ─── Recommended + catalog ───────────────────────────────────────────────────

/** Bytes to show for [model]: the live size once known, otherwise the catalog estimate (marked with "~"). */
private fun sizeLabel(model: CatalogModel, state: ModelsUiState): String {
    val live = state.bestFileFor(model)?.sizeBytes
    return if (live != null && live > 0) formatBytes(live) else "~" + formatBytes(model.approxBytes)
}

/** Bytes of an interrupted download of [model] still on disk (0 if none). */
private fun partialFor(model: CatalogModel, state: ModelsUiState): Long {
    val exact = state.bestFileFor(model)?.fileName?.let { state.partials[it] }
    if (exact != null) return exact
    return state.partials.entries.firstOrNull { catalogMatchFor(it.key) == model }?.value ?: 0L
}

private fun modelStateOf(model: CatalogModel, state: ModelsUiState): CatalogModelState {
    val active = state.activeDownload
    return catalogModelState(
        model = model,
        downloaded = state.downloadedModels,
        loadedName = state.loadedName,
        downloadingRepoId = active?.repoId,
        downloadFraction = active?.fraction ?: 0f,
    )
}

private fun downloadLabel(model: CatalogModel, state: ModelsUiState): String {
    val partial = partialFor(model, state)
    val total = state.bestFileFor(model)?.sizeBytes ?: model.approxBytes
    return if (partial > 0) "Resume · ${formatBytes((total - partial).coerceAtLeast(0))} left" else "Download · ${sizeLabel(model, state)}"
}

/** The single thing to do when there is no model: one card, one button. */
@Composable
private fun RecommendedCard(
    model: CatalogModel,
    state: ModelsUiState,
    onDownload: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val modelState = modelStateOf(model, state)
    val busy = state.activeDownload != null || state.startingRepo != null
    AppCard(modifier.fillMaxWidth(), containerColor = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(AppSpacing.md), verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(Icons.Outlined.CloudDownload, accent = true)
                Spacer(Modifier.width(AppSpacing.md))
                Column(Modifier.weight(1f)) {
                    Text(model.displayName, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        model.description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = AppSpacing.xs),
                    )
                }
            }
            if (state.totalRamBytes > 0) {
                Text(
                    "Picked for your phone's ${String.format(Locale.US, "%.1f", ramGb(state.totalRamBytes))} GB of memory.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (modelState is CatalogModelState.Downloading) {
                StatusPill("Downloading ${(modelState.fraction * 100).toInt()}%", tone = Tone.Warning)
            } else {
                PrimaryButton(
                    text = downloadLabel(model, state),
                    onClick = onDownload,
                    icon = null,
                    enabled = !busy,
                    loading = state.startingRepo == model.repoId,
                )
                Text(
                    if (state.activeDownload != null) "One download at a time. Wait for the current one to finish."
                    else "Large file. Best on Wi-Fi. Works offline once downloaded.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** A compact catalog entry under "More models". The action always matches the model's real state. */
@Composable
private fun CatalogRow(
    model: CatalogModel,
    state: ModelsUiState,
    onDownload: () -> Unit,
    onUse: (File) -> Unit,
    modifier: Modifier = Modifier,
) {
    val modelState = modelStateOf(model, state)
    val fit = modelFit(model, state.totalRamBytes)
    val upgrade = isUpgradeFor(model, state.totalRamBytes)
    val busy = state.activeDownload != null || state.startingRepo != null
    val loadingHere = modelState is CatalogModelState.Downloaded && modelState.file.nameWithoutExtension == state.loadingName
    AppCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(AppSpacing.md), verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                Text(
                    model.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f, fill = false),
                )
                when (modelState) {
                    is CatalogModelState.InUse -> StatusPill("In use", tone = Tone.Positive)
                    is CatalogModelState.Downloaded ->
                        if (loadingHere) StatusPill("Loading…", tone = Tone.Warning) else StatusPill("On this phone", dot = false)
                    is CatalogModelState.Downloading -> StatusPill("Downloading", tone = Tone.Warning)
                    CatalogModelState.NotDownloaded -> if (upgrade) StatusPill("Good fit for this phone", tone = Tone.Positive, dot = false)
                }
            }
            Text(
                model.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            when (modelState) {
                is CatalogModelState.NotDownloaded -> {
                    if (fit == ModelFit.Tight) {
                        Text(
                            "May be slow or fail on this phone (needs about ${model.minRamGb.toInt()} GB of memory).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.extras.warning,
                        )
                    }
                    SecondaryButton(
                        text = downloadLabel(model, state),
                        onClick = onDownload,
                        enabled = !busy,
                    )
                }

                is CatalogModelState.Downloading -> LinearProgressIndicator(
                    progress = { modelState.fraction.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(6.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )

                is CatalogModelState.Downloaded -> if (!loadingHere) SecondaryButton(
                    text = "Use this model",
                    onClick = { onUse(modelState.file) },
                    icon = Icons.Outlined.PlayArrow,
                )

                is CatalogModelState.InUse -> Unit
            }
        }
    }
}

/** A quiet full-width row that opens/closes a section. */
@Composable
private fun DisclosureRow(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AppCard(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .semantics(mergeDescendants = true) { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                .clickable(
                    onClickLabel = if (expanded) "Hide" else "Show",
                    role = Role.Button,
                    onClick = onToggle,
                )
                .heightIn(min = 64.dp)
                .padding(horizontal = AppSpacing.md, vertical = AppSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconTile(icon)
            Spacer(Modifier.width(AppSpacing.md))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.width(AppSpacing.sm))
            Icon(
                if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ─── Your own model ──────────────────────────────────────────────────────────

@Composable
private fun FileRow(file: HfModelFile, enabled: Boolean, onPhone: Boolean, onDownload: () -> Unit, warn: Boolean = false) {
    Column(Modifier.fillMaxWidth().padding(vertical = AppSpacing.sm), verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        Text(
            file.fileName,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
            Text(
                formatBytes(file.sizeBytes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (warn) StatusPill("May not run", tone = Tone.Warning, dot = false)
            if (onPhone) StatusPill("On this phone", dot = false)
        }
        if (!onPhone) {
            SecondaryButton(text = "Download · ${formatBytes(file.sizeBytes)}", onClick = onDownload, enabled = enabled)
        }
    }
}

/** Import a file, or paste a Hugging Face link (fine-tunes, private repos) and authenticate with the saved token. */
@Composable
private fun CustomModelCard(
    state: CustomRepoState,
    token: String,
    tokenStatus: TokenStatus?,
    anotherDownloadRunning: Boolean,
    onPhone: Set<String>,
    onImportModel: (() -> Unit)?,
    onInput: (String) -> Unit,
    onFind: () -> Unit,
    onDownload: (HfModelFile) -> Unit,
    onSaveToken: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val focusManager = LocalFocusManager.current
    var editingToken by rememberSaveable { mutableStateOf(false) }

    AppCard(modifier.fillMaxWidth()) {
        Column(Modifier.padding(AppSpacing.md), verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
            if (onImportModel != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconTile(Icons.Outlined.FolderOpen)
                    Spacer(Modifier.width(AppSpacing.md))
                    Column(Modifier.weight(1f)) {
                        Text("From a file", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                        Text(
                            "Already have a .litertlm file on this phone? Import it.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                SecondaryButton(text = "Import a file", onClick = onImportModel, icon = Icons.Outlined.FolderOpen)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(Icons.Outlined.Link)
                Spacer(Modifier.width(AppSpacing.md))
                Column(Modifier.weight(1f)) {
                    Text("From Hugging Face", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        "Paste a link to a fine-tuned, private or gated .litertlm model. Add a token below if it needs one.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            OutlinedTextField(
                value = state.input,
                onValueChange = onInput,
                label = { Text("Link or name") },
                placeholder = { Text("huggingface.co/you/my-model") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.None,
                    autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Search,
                ),
                keyboardActions = KeyboardActions(onSearch = {
                    focusManager.clearFocus()
                    if (state.input.isNotBlank() && !state.loading) onFind()
                }),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
            )

            // The one place the Hugging Face token lives: the same token the downloads use.
            TokenRow(
                token = token,
                tokenStatus = tokenStatus,
                editing = editingToken,
                onToggle = { editingToken = !editingToken },
            )
            Expandable(editingToken) {
                TokenEditor(token = token, focusManager = focusManager, onSave = {
                    onSaveToken(it)
                    editingToken = false
                })
            }

            PrimaryButton(
                text = if (state.loading) "Looking…" else "Find model files",
                onClick = {
                    focusManager.clearFocus()
                    onFind()
                },
                enabled = state.input.isNotBlank() && !state.loading,
            )

            state.error?.let { InlineNotice(text = it, tone = Tone.Negative) }

            if (state.loading) {
                Box(Modifier.fillMaxWidth().padding(AppSpacing.sm), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 3.dp)
                }
            }

            val files = state.files
            if (!files.isNullOrEmpty()) {
                Column {
                    Text(
                        state.ref?.repoId.orEmpty(),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = AppSpacing.xs),
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    if (anotherDownloadRunning) {
                        Text(
                            "One download at a time. Wait for the current one to finish.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = AppSpacing.sm),
                        )
                    }
                    files.forEachIndexed { index, file ->
                        if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        FileRow(
                            file = file,
                            enabled = !anotherDownloadRunning,
                            onPhone = file.fileName in onPhone,
                            onDownload = { onDownload(file) },
                            warn = !isAndroidSuitableModelFile(file.fileName),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TokenRow(token: String, tokenStatus: TokenStatus?, editing: Boolean, onToggle: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.Outlined.Key,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(AppSpacing.sm))
        Text(
            when {
                token.isBlank() -> "No token. Fine for public models."
                tokenStatus != null -> tokenStatus.text
                else -> "Token saved on this phone"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = if (tokenStatus?.ok == false) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        QuietButton(
            text = if (editing) "Close" else if (token.isBlank()) "Add token" else "Change",
            onClick = onToggle,
            modifier = Modifier,
        )
    }
}

/** The one place a Hugging Face token is entered. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun TokenEditor(token: String, focusManager: FocusManager, onSave: (String) -> Unit) {
    var draft by remember(token) { mutableStateOf(token) }
    var visible by rememberSaveable { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current
    val canSave = draft.trim() != token
    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        Text(
            "Needed for private models and ones that ask you to accept a license. Create a \"read\" token on Hugging Face. " +
                "It stays encrypted on this phone and is only ever sent to Hugging Face.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        QuietButton(
            text = "Open huggingface.co/settings/tokens",
            onClick = { runCatching { uriHandler.openUri("https://huggingface.co/settings/tokens") } },
        )
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            label = { Text("Token") },
            placeholder = { Text("hf_…") },
            singleLine = true,
            visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                IconButton(onClick = { visible = !visible }, modifier = Modifier.size(48.dp)) {
                    Icon(
                        if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                        contentDescription = if (visible) "Hide token" else "Show token",
                    )
                }
            },
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                focusManager.clearFocus()
                if (canSave) onSave(draft)
            }),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.Password },
        )
        // Secondary: the card's one primary action is "Find model files".
        SecondaryButton(text = "Save and check token", onClick = { onSave(draft) }, enabled = canSave)
    }
}
