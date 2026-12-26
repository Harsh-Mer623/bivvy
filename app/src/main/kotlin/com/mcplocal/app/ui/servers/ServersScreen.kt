package com.mcplocal.app.ui.servers

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.selection.toggleable
import com.mcplocal.app.ui.components.OnOffWord
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mcplocal.app.mcp.CURATED_MCP_SERVERS
import com.mcplocal.app.mcp.CuratedMcpServer
import com.mcplocal.app.mcp.HeadersResult
import com.mcplocal.app.mcp.McpConfigParseResult
import com.mcplocal.app.mcp.McpReconnectPolicy
import com.mcplocal.app.mcp.McpServer
import com.mcplocal.app.mcp.McpServerState
import com.mcplocal.app.mcp.UrlCheck
import com.mcplocal.app.mcp.buildHeaders
import com.mcplocal.app.mcp.checkConnectionName
import com.mcplocal.app.mcp.checkServerUrl
import com.mcplocal.app.mcp.describeConnectionError
import com.mcplocal.app.mcp.parseMcpServerConfigDetailed
import com.mcplocal.app.mcp.suggestNameFromUrl
import com.mcplocal.app.mcp.urlIdentity
import com.mcplocal.app.ui.components.AppCard
import com.mcplocal.app.ui.components.ConfirmDialog
import com.mcplocal.app.ui.components.EmptyState
import com.mcplocal.app.ui.components.Expandable
import com.mcplocal.app.ui.components.GroupDivider
import com.mcplocal.app.ui.components.IconTile
import com.mcplocal.app.ui.components.InlineNotice
import com.mcplocal.app.ui.components.ListRow
import com.mcplocal.app.ui.components.PrimaryButton
import com.mcplocal.app.ui.components.QuietButton
import com.mcplocal.app.ui.components.RowGroup
import com.mcplocal.app.ui.components.ScreenHeader
import com.mcplocal.app.ui.components.SecondaryButton
import com.mcplocal.app.ui.components.SectionHeader
import com.mcplocal.app.ui.components.SegmentedChoice
import com.mcplocal.app.ui.components.StatusPill
import com.mcplocal.app.ui.components.Tone
import com.mcplocal.app.ui.theme.AppSpacing
import com.mcplocal.app.ui.theme.LocalReducedMotion
import com.mcplocal.app.ui.theme.Springs
import com.mcplocal.app.ui.theme.extras

/** Tools tab: the connections (MCP servers) the assistant can use, plus the flow to add more. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ServersScreen(
    viewModel: ServersViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val reduced = LocalReducedMotion.current
    val listState = rememberLazyListState()
    var showAddSheet by rememberSaveable { mutableStateOf(false) }
    var pendingRemoval by rememberSaveable { mutableStateOf<String?>(null) }
    var builtInExpanded by rememberSaveable { mutableStateOf(false) }

    // New connections land at the top of the list; bring them into view so the tap visibly did something.
    LaunchedEffect(state.focus) {
        if (state.focus != null) {
            if (reduced) listState.scrollToItem(0) else listState.animateScrollToItem(0)
            viewModel.consumeFocus()
        }
    }
    // A finished add closes the sheet.
    LaunchedEffect(state.add) {
        if (state.add is AddProgress.Done) {
            showAddSheet = false
            viewModel.resetAdd()
        }
    }

    val recommended = CURATED_MCP_SERVERS.firstOrNull { it.recommended }
    val firstRun = state.stored.isEmpty()

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(bottom = AppSpacing.xxl * 2),
    ) {
        item(key = "header") {
            ScreenHeader(
                title = "Tools",
                subtitle = "Connect apps and services your assistant can use.",
            ) {
                IconButton(onClick = { showAddSheet = true }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.Add, contentDescription = "Add a connection", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }

        val message = state.message
        if (message != null) {
            item(key = "notice") {
                InlineNotice(
                    text = message,
                    onDismiss = viewModel::dismissMessage,
                    modifier = Modifier
                        .padding(horizontal = AppSpacing.md, vertical = AppSpacing.sm)
                        .semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        }

        if (firstRun) {
            item(key = "empty") {
                EmptyState(
                    icon = Icons.Outlined.Extension,
                    title = "Give your assistant more abilities",
                    body = "A connection links your assistant to an outside service, like weather or documentation, " +
                        "so it can look things up for you. Your chats stay on this phone. Only the details of a " +
                        "request, like a city name, go to that service.",
                    action = recommended?.let { rec ->
                        {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                PrimaryButton("Add ${rec.name}", onClick = { viewModel.addCurated(rec) })
                                if (rec.tryAsking.isNotEmpty()) {
                                    Text(
                                        "Then try asking: \u201C${rec.tryAsking}\u201D",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = AppSpacing.md),
                                    )
                                }
                            }
                        }
                    },
                )
            }
        } else {
            item(key = "connectedHeader") { SectionHeader("Connected") }
            items(state.stored, key = { "server:${it.name}" }) { server ->
                val live = state.configured.firstOrNull { it.server.name == server.name }
                ConnectionCard(
                    live = live,
                    stored = server,
                    onToggle = { viewModel.toggleEnabled(server.name, it) },
                    onReconnect = { viewModel.reconnect(server.name) },
                    onRemove = { pendingRemoval = server.name },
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

        item(key = "addHeader") { SectionHeader(if (firstRun) "Or pick another" else "Add a connection") }
        item(key = "addGroup") {
            RowGroup {
                CURATED_MCP_SERVERS
                    .filter { !(firstRun && it.recommended) }
                    .forEach { curated ->
                        val added = state.stored.any { it.name.equals(curated.name, ignoreCase = true) }
                        CuratedRow(curated, added = added, onAdd = { viewModel.addCurated(curated) })
                        GroupDivider()
                    }
                ListRow(
                    title = "Add your own",
                    subtitle = "Type an address, or paste settings from another app",
                    icon = Icons.Outlined.Link,
                    onClick = { showAddSheet = true },
                )
            }
        }
        item(key = "privacy") {
            Text(
                "A connection can do things for you, so your assistant asks before using it. " +
                    "You can switch any connection off or remove it at any time.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = AppSpacing.lg, vertical = AppSpacing.sm),
            )
        }

        item(key = "builtInHeader") { SectionHeader("Built in") }
        item(key = "builtIn") {
            RowGroup {
                ListRow(
                    title = "Always available",
                    subtitle = "Alarms, calendar, notes, web search…",
                    icon = Icons.Outlined.Build,
                    onClick = { builtInExpanded = !builtInExpanded },
                    trailing = {
                        Icon(
                            if (builtInExpanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                            contentDescription = if (builtInExpanded) "Hide details" else "Show details",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    },
                )
                Expandable(builtInExpanded) {
                    Text(
                        "These work without any setup. Your assistant asks before it does anything on your phone, " +
                            "and you can review what it is allowed to do in Settings.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 72.dp, end = AppSpacing.md, bottom = AppSpacing.md),
                    )
                }
            }
        }
    }

    if (showAddSheet) {
        ModalBottomSheet(
            onDismissRequest = {
                viewModel.resetAdd()
                showAddSheet = false
            },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            AddConnectionSheet(
                existing = state.stored,
                add = state.add,
                onTestAndAdd = viewModel::testAndAdd,
                onAddAnyway = viewModel::saveWithoutTest,
                onEdit = viewModel::resetAdd,
                onImport = { servers ->
                    viewModel.importServers(servers)
                    showAddSheet = false
                },
            )
        }
    }

    pendingRemoval?.let { name ->
        ConfirmDialog(
            title = "Remove $name?",
            text = "Your assistant can no longer use it. Any token or sign-in details saved with it, " +
                "and any \u201Calways allow\u201D choices for it, are deleted too.",
            confirmLabel = "Remove",
            destructive = true,
            onConfirm = {
                viewModel.remove(name)
                pendingRemoval = null
            },
            onDismiss = { pendingRemoval = null },
        )
    }
}

// ─── Starter list ────────────────────────────────────────────────────────────

@Composable
private fun CuratedRow(curated: CuratedMcpServer, added: Boolean, onAdd: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .padding(horizontal = AppSpacing.md, vertical = AppSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconTile(Icons.Outlined.Extension)
        Spacer(Modifier.width(AppSpacing.md))
        Column(Modifier.weight(1f)) {
            Text(curated.name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(curated.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (curated.tryAsking.isNotEmpty()) {
                Text(
                    "Try: \u201C${curated.tryAsking}\u201D",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = AppSpacing.xs),
                )
            }
            if (curated.operator.isNotEmpty()) {
                Text(curated.operator, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.width(AppSpacing.sm))
        if (added) {
            StatusPill("Added", tone = Tone.Positive)
        } else {
            TextButton(
                onClick = onAdd,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = "Add ${curated.name}" },
            ) { Text("Add", style = MaterialTheme.typography.labelLarge) }
        }
    }
}

// ─── Connection row ──────────────────────────────────────────────────────────

internal enum class ConnectionKind { Connecting, Connected, Reconnecting, Failed, Off }

/**
 * Enabled servers are always either connected, failed or on their way (the ViewModel connects every enabled
 * server), so "no live state yet" and "live state without result" both mean Connecting, never "Not connected".
 */
internal fun connectionKind(live: McpServerState?, stored: McpServer): ConnectionKind = when {
    !stored.enabled -> ConnectionKind.Off
    live == null -> ConnectionKind.Connecting
    live.connected -> ConnectionKind.Connected
    live.reconnecting -> ConnectionKind.Reconnecting
    live.error != null -> ConnectionKind.Failed
    else -> ConnectionKind.Connecting
}

private fun statusLabel(kind: ConnectionKind, live: McpServerState?): String = when (kind) {
    ConnectionKind.Connecting -> "Connecting…"
    ConnectionKind.Connected -> when (val n = live?.tools?.size ?: 0) {
        0 -> "Connected · no tools"
        1 -> "Connected · 1 tool"
        else -> "Connected · $n tools"
    }
    ConnectionKind.Reconnecting -> "Reconnecting (attempt ${live?.reconnectAttempt ?: 1} of ${McpReconnectPolicy.MAX_ATTEMPTS})"
    ConnectionKind.Failed -> "Can't connect · ${describeConnectionError(live?.error).title}"
    ConnectionKind.Off -> "Off"
}

@Composable
private fun statusColor(kind: ConnectionKind): Color = when (kind) {
    ConnectionKind.Connected -> MaterialTheme.extras.successText
    ConnectionKind.Connecting, ConnectionKind.Reconnecting -> MaterialTheme.extras.warningText
    ConnectionKind.Failed -> MaterialTheme.extras.errorText
    ConnectionKind.Off -> MaterialTheme.colorScheme.onSurfaceVariant
}

@Composable
private fun ConnectionCard(
    live: McpServerState?,
    stored: McpServer,
    onToggle: (Boolean) -> Unit,
    onReconnect: () -> Unit,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val kind = connectionKind(live, stored)
    var expanded by rememberSaveable(stored.name) { mutableStateOf(false) }
    var showAllTools by rememberSaveable(stored.name) { mutableStateOf(false) }
    val tools = live?.tools.orEmpty()

    AppCard(modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = AppSpacing.md, top = AppSpacing.xs, bottom = AppSpacing.xs, end = AppSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // One TalkBack stop for "name, status" that expands the card; the switch stays its own stop.
            Row(
                Modifier
                    .weight(1f)
                    .heightIn(min = 64.dp)
                    .clickable(
                        onClickLabel = if (expanded) "Hide details" else "Show details",
                        role = Role.Button,
                        onClick = { expanded = !expanded },
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconTile(if (stored.isStdio) Icons.Outlined.Terminal else Icons.Outlined.Cloud)
                Spacer(Modifier.width(AppSpacing.md))
                Column(Modifier.weight(1f)) {
                    Text(
                        stored.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    // Status in words, tinted: no dot. Announced politely when it changes.
                    Text(
                        statusLabel(kind, live),
                        style = MaterialTheme.typography.bodyMedium.copy(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic),
                        color = statusColor(kind),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    )
                }
                Icon(
                    if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = AppSpacing.xs),
                )
            }
            Box(
                Modifier
                    .heightIn(min = 48.dp)
                    .toggleable(value = stored.enabled, role = Role.Switch, onValueChange = onToggle)
                    .semantics { contentDescription = "Use ${stored.name}" },
                contentAlignment = Alignment.Center,
            ) { OnOffWord(stored.enabled) }
        }

        // The one recovery action. (Healthy connections get "Reconnect" in the details instead.)
        if (kind == ConnectionKind.Failed) {
            QuietButton(
                text = "Retry",
                onClick = onReconnect,
                modifier = Modifier.padding(start = 72.dp - AppSpacing.sm, bottom = AppSpacing.xs),
            )
        }

        Expandable(expanded) {
            Column(
                Modifier.padding(start = AppSpacing.md, end = AppSpacing.md, bottom = AppSpacing.md),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
            ) {
                Text(
                    if (stored.isStdio) {
                        "Runs on this phone in a private Linux sandbox"
                    } else {
                        "Online service" + (stored.url?.let { "\n$it" } ?: "")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (stored.url?.startsWith("http://", ignoreCase = true) == true) {
                    Text(
                        "Not encrypted. Anything sent to it can be read on the network.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.extras.warning,
                    )
                }
                if (stored.headers.isNotEmpty() || stored.env.isNotEmpty()) {
                    Text(
                        "Sign-in details are saved on this phone, encrypted.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                val error = live?.error
                if (live != null && error != null && !live.connected) {
                    val problem = describeConnectionError(error)
                    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                        Text(problem.title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
                        Text(problem.hint, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                        problem.detail?.let {
                            Text(
                                it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                if (kind == ConnectionKind.Connected && tools.isEmpty()) {
                    Text(
                        "This connection didn't list any tools, so your assistant has nothing to use from it yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (tools.isNotEmpty()) {
                    Text(
                        "What it can do (${tools.size})",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = AppSpacing.xs).semantics { heading() },
                    )
                    val shown = if (showAllTools) tools else tools.take(TOOLS_PREVIEW)
                    shown.forEach { tool ->
                        Column {
                            Text(humanizeToolName(tool.name), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                            tool.description?.takeIf { it.isNotBlank() }?.let {
                                Text(
                                    it.trim(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    if (tools.size > TOOLS_PREVIEW) {
                        QuietButton(
                            text = if (showAllTools) "Show fewer" else "Show all ${tools.size}",
                            onClick = { showAllTools = !showAllTools },
                            modifier = Modifier,
                        )
                    }
                    Text(
                        "Your assistant asks before using these.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    Modifier.padding(top = AppSpacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (kind != ConnectionKind.Failed) {
                        SecondaryButton(
                            text = "Reconnect",
                            onClick = onReconnect,
                            modifier = Modifier.weight(1f),
                            icon = Icons.Outlined.Refresh,
                            enabled = kind != ConnectionKind.Connecting && stored.enabled,
                        )
                    }
                    QuietButton(text = "Remove", onClick = onRemove, modifier = Modifier.weight(1f), destructive = true)
                }
            }
        }
    }
}

/** `get_current_weather` → `Get current weather`. Tool names are identifiers; people read words. */
internal fun humanizeToolName(name: String): String {
    val spaced = name
        .replace(Regex("([a-z0-9])([A-Z])"), "$1 $2")
        .replace('_', ' ')
        .replace('-', ' ')
        .trim()
        .lowercase()
    return spaced.replaceFirstChar { it.uppercase() }.ifEmpty { name }
}

// ─── Add-connection sheet ────────────────────────────────────────────────────

/** One editable header row, e.g. "X-Api-Key" -> "…". */
private data class HeaderRow(val key: String = "", val value: String = "")

private val headerRowsSaver = listSaver<SnapshotStateList<HeaderRow>, String>(
    save = { rows -> rows.flatMap { listOf(it.key, it.value) } },
    restore = { flat -> flat.chunked(2).map { HeaderRow(it[0], it.getOrElse(1) { "" }) }.toMutableStateList() },
)

@Composable
private fun AddConnectionSheet(
    existing: List<McpServer>,
    add: AddProgress,
    onTestAndAdd: (String, String, Map<String, String>) -> Unit,
    onAddAnyway: () -> Unit,
    onEdit: () -> Unit,
    onImport: (List<McpServer>) -> Unit,
) {
    var mode by rememberSaveable { mutableIntStateOf(0) }
    // No navigationBarsPadding/imePadding here: ModalBottomSheet already insets its content for both.
    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = AppSpacing.md)
            .padding(bottom = AppSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
    ) {
        Text(
            "Add a connection",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        SegmentedChoice(options = listOf("Address", "Paste settings"), selectedIndex = mode, onSelect = {
            if (add !is AddProgress.Testing) {
                onEdit()
                mode = it
            }
        })
        if (mode == 0) UrlForm(existing, add, onTestAndAdd, onAddAnyway, onEdit) else ConfigForm(existing, onImport)
    }
}

@Composable
private fun UrlForm(
    existing: List<McpServer>,
    add: AddProgress,
    onTestAndAdd: (String, String, Map<String, String>) -> Unit,
    onAddAnyway: () -> Unit,
    onEdit: () -> Unit,
) {
    val focusManager = LocalFocusManager.current
    var name by rememberSaveable { mutableStateOf("") }
    var url by rememberSaveable { mutableStateOf("") }
    var token by rememberSaveable { mutableStateOf("") }
    var showToken by rememberSaveable { mutableStateOf(false) }
    var showHelp by rememberSaveable { mutableStateOf(false) }
    var submitted by rememberSaveable { mutableStateOf(false) }
    var advanced by rememberSaveable { mutableStateOf(false) }
    val headerRows = rememberSaveable(saver = headerRowsSaver) { mutableStateListOf<HeaderRow>() }
    val fieldShape = MaterialTheme.shapes.medium
    val busy = add is AddProgress.Testing

    val urlCheck = if (url.isBlank()) null else checkServerUrl(url)
    val duplicateOf = (urlCheck as? UrlCheck.Valid)?.let { ok ->
        existing.firstOrNull { it.url != null && urlIdentity(it.url) == urlIdentity(ok.url) }
    }
    val urlError = when {
        url.isBlank() -> "Enter the server address."
        urlCheck is UrlCheck.Invalid -> urlCheck.reason
        duplicateOf != null -> "You already have this server, as \"${duplicateOf.name}\"."
        else -> null
    }
    val effectiveName = name.trim().ifEmpty { suggestNameFromUrl(url) }
    val nameError = if (name.isBlank() && url.isBlank()) null else checkConnectionName(effectiveName, existing.map { it.name })
    val headerResult = buildHeaders(token, headerRows.map { it.key to it.value })
    val headerError = (headerResult as? HeadersResult.Error)?.message
    val warning = (urlCheck as? UrlCheck.Valid)?.warning
    val sendsSecrets = token.isNotBlank() || headerRows.any { it.value.isNotBlank() }

    fun edited(block: () -> Unit) {
        block()
        if (add is AddProgress.Failed) onEdit()
    }

    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        OutlinedTextField(
            value = url,
            onValueChange = { v -> edited { url = v } },
            label = { Text("Server address") },
            placeholder = { Text("https://example.com/mcp") },
            isError = submitted && urlError != null,
            supportingText = {
                Text(
                    when {
                        submitted && urlError != null -> urlError
                        warning != null -> warning
                        else -> "Usually ends in /mcp. Look for it on the service's website."
                    },
                )
            },
            singleLine = true,
            enabled = !busy,
            shape = fieldShape,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false, // never "fix" a URL into words
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Next,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        TextButton(onClick = { showHelp = !showHelp }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(if (showHelp) "Hide help" else "What's this?")
        }
        Expandable(showHelp) {
            Text(
                "A connection is an online service your assistant can use, like weather or a documentation search. " +
                    "Its address is a web link, often listed on the service's site under \u201CMCP\u201D, " +
                    "\u201CConnect\u201D or \u201CDevelopers\u201D. Older addresses ending in /sse are not supported.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedTextField(
            value = name,
            onValueChange = { v -> edited { name = v } },
            label = { Text("Name (optional)") },
            placeholder = { if (url.isNotBlank()) Text(suggestNameFromUrl(url)) },
            isError = submitted && nameError != null,
            supportingText = { Text(if (submitted && nameError != null) nameError else "Filled in from the address if you leave it empty.") },
            singleLine = true,
            enabled = !busy,
            shape = fieldShape,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        SecretField(
            value = token,
            onValueChange = { v -> edited { token = v } },
            label = "Access token (optional)",
            visible = showToken,
            onToggleVisible = { showToken = !showToken },
            enabled = !busy,
            imeAction = if (advanced) ImeAction.Next else ImeAction.Done,
            onDone = { focusManager.clearFocus() },
            supportingText = "Only if the service asks for a key. Saved encrypted on this phone.",
        )

        TextButton(onClick = { advanced = !advanced }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(if (advanced) "Hide custom headers" else "Custom headers (advanced)")
        }
        Expandable(advanced) {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                headerRows.forEachIndexed { index, row ->
                    val label = row.key.ifBlank { "header ${index + 1}" }
                    // Stacked: side by side each field would be ~116dp wide on a 320dp screen.
                    OutlinedTextField(
                        value = row.key,
                        onValueChange = { v -> edited { headerRows[index] = row.copy(key = v) } },
                        label = { Text("Header name") },
                        placeholder = { Text("X-Api-Key") },
                        singleLine = true,
                        enabled = !busy,
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next),
                        shape = fieldShape,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    var visible by rememberSaveable(index) { mutableStateOf(false) }
                    SecretField(
                        value = row.value,
                        onValueChange = { v -> edited { headerRows[index] = row.copy(value = v) } },
                        label = "Header value",
                        visible = visible,
                        onToggleVisible = { visible = !visible },
                        enabled = !busy,
                        imeAction = if (index == headerRows.lastIndex) ImeAction.Done else ImeAction.Next,
                        onDone = { focusManager.clearFocus() },
                    )
                    QuietButton(
                        text = "Remove $label",
                        onClick = { edited { headerRows.removeAt(index) } },
                        modifier = Modifier,
                        destructive = true,
                    )
                }
                TextButton(onClick = { headerRows.add(HeaderRow()) }, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp)) {
                    Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(AppSpacing.sm))
                    Text("Add a header")
                }
            }
        }
        if (submitted && headerError != null) {
            InlineNotice(text = headerError, tone = Tone.Negative)
        }
        if (warning != null && sendsSecrets) {
            InlineNotice(
                text = "This address isn't encrypted, so your token would travel in the clear. Only continue on a network you trust.",
                tone = Tone.Warning,
            )
        }

        when (add) {
            is AddProgress.Testing -> {
                Text(
                    "Connecting to ${add.name}… this can take up to 30 seconds.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
            is AddProgress.Failed -> {
                InlineNotice(
                    text = "${add.problem.title}. ${add.problem.hint}",
                    tone = Tone.Negative,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive },
                )
                add.problem.detail?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            else -> Unit
        }

        PrimaryButton(
            text = when (add) {
                is AddProgress.Testing -> "Connecting…"
                is AddProgress.Failed -> "Try again"
                else -> "Connect"
            },
            loading = busy,
            onClick = {
                submitted = true
                if (urlError == null && nameError == null && headerResult is HeadersResult.Ok) {
                    focusManager.clearFocus()
                    onTestAndAdd(effectiveName, (urlCheck as UrlCheck.Valid).url, headerResult.headers)
                }
            },
            modifier = Modifier.fillMaxWidth().padding(top = AppSpacing.sm),
        )
        if (busy) {
            QuietButton("Cancel", onClick = onEdit)
        } else if (add is AddProgress.Failed) {
            SecondaryButton("Add anyway", onClick = onAddAnyway)
            Text(
                "Saves it without a working connection, so you can fix it or retry later, for example once you're back online.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Password-style text field with a show/hide toggle; secrets are masked by default. */
@Composable
private fun SecretField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    visible: Boolean,
    onToggleVisible: () -> Unit,
    enabled: Boolean,
    imeAction: ImeAction,
    onDone: () -> Unit,
    supportingText: String? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        supportingText = supportingText?.let { { Text(it) } },
        singleLine = true,
        enabled = enabled,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            IconButton(onClick = onToggleVisible, modifier = Modifier.size(48.dp)) {
                Icon(
                    if (visible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                    contentDescription = if (visible) "Hide $label" else "Show $label",
                )
            }
        },
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Password,
            imeAction = imeAction,
        ),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Cap on what we'll even try to parse: a real config is a few hundred characters. */
private const val MAX_CONFIG_CHARS = 20_000

@Composable
private fun ConfigForm(existing: List<McpServer>, onImport: (List<McpServer>) -> Unit) {
    var json by rememberSaveable { mutableStateOf("") }
    var reviewing by rememberSaveable { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current

    val result: McpConfigParseResult? = remember(json, reviewing) {
        if (!reviewing) {
            null
        } else if (json.length > MAX_CONFIG_CHARS) {
            McpConfigParseResult(error = "That's too long to be a connection config (limit ${MAX_CONFIG_CHARS / 1000},000 characters).")
        } else {
            parseMcpServerConfigDetailed(json)
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        if (result == null) {
            Text(
                "Already set this up in another app, like Claude Desktop or Cursor? Paste its connection settings here. " +
                    "Entries with an address connect over the internet. Entries with a command run on this phone.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = json,
                onValueChange = { json = it },
                label = { Text("Settings (JSON)") },
                placeholder = { Text("{ \"mcpServers\": { \"name\": { \"url\": \"https://…\" } } }") },
                supportingText = { Text("Or just paste a single address.") },
                minLines = 5,
                maxLines = 10,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Default),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
            )
            SecondaryButton(
                "Paste from clipboard",
                onClick = { clipboard.getText()?.text?.let { json = it } },
                icon = Icons.Outlined.ContentPaste,
            )
            PrimaryButton(
                text = "Review",
                onClick = { reviewing = true },
                enabled = json.isNotBlank(),
                modifier = Modifier.fillMaxWidth().padding(top = AppSpacing.xs),
            )
        } else {
            ConfigReview(result, existing, onBack = { reviewing = false }, onImport = onImport)
        }
    }
}

@Composable
private fun ConfigReview(
    result: McpConfigParseResult,
    existing: List<McpServer>,
    onBack: () -> Unit,
    onImport: (List<McpServer>) -> Unit,
) {
    result.error?.let { InlineNotice(text = it, tone = Tone.Negative, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive }) }

    val fresh = result.servers.filter { p ->
        existing.none { it.name.equals(p.server.name, ignoreCase = true) } &&
            (p.server.url == null || existing.none { it.url != null && urlIdentity(it.url) == urlIdentity(p.server.url) })
    }
    val localCount = fresh.count { it.server.isStdio }

    if (result.servers.isNotEmpty()) {
        Text(
            "Found ${result.servers.size} connection${if (result.servers.size == 1) "" else "s"}",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
    }
    result.servers.forEach { parsed ->
        val server = parsed.server
        val duplicate = parsed !in fresh
        AppCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(AppSpacing.md), verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                Text(server.name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    if (server.isStdio) {
                        "Runs on this phone: ${server.command} ${server.args.joinToString(" ")}".trim()
                    } else {
                        "Online: ${server.url}"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                if (server.headers.isNotEmpty() || server.env.isNotEmpty()) {
                    Text(
                        "Includes sign-in details. They're saved encrypted.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (duplicate) {
                    Text("You already have this one. It will be skipped.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.extras.warning)
                }
                parsed.notes.forEach {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.extras.warning)
                }
            }
        }
    }
    if (result.problems.isNotEmpty()) {
        Text("Skipped", style = MaterialTheme.typography.labelLarge, modifier = Modifier.semantics { heading() })
        result.problems.forEach {
            Text(
                "${it.name?.let { n -> "\u201C$n\u201D " }.orEmpty()}${it.reason}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    if (localCount > 0) {
        InlineNotice(
            text = "$localCount of these run${if (localCount == 1) "s" else ""} on this phone in a Linux sandbox. " +
                "The first time, the sandbox downloads about 100 MB (Wi-Fi recommended), then it's kept for next time. " +
                "Only add commands you trust: they run with the access you give them.",
            tone = Tone.Warning,
        )
    }

    if (fresh.isNotEmpty()) {
        PrimaryButton(
            text = "Add ${fresh.size} connection${if (fresh.size == 1) "" else "s"}",
            onClick = { onImport(fresh.map { it.server }) },
            modifier = Modifier.fillMaxWidth().padding(top = AppSpacing.sm),
        )
    }
    QuietButton(if (fresh.isNotEmpty()) "Back to edit" else "Edit what you pasted", onClick = onBack)
}

private const val TOOLS_PREVIEW = 6
