package com.mcplocal.app.ui.memory

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Memory as MemoryIcon
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mcplocal.app.data.Memory
import com.mcplocal.app.data.MemoryRepository
import com.mcplocal.app.ui.components.AppCard
import com.mcplocal.app.ui.components.ConfirmDialog
import com.mcplocal.app.ui.components.EmptyState
import com.mcplocal.app.ui.components.InlineNotice
import com.mcplocal.app.ui.components.PageTopBar
import com.mcplocal.app.ui.components.PrimaryButton
import com.mcplocal.app.ui.components.SegmentedChoice
import com.mcplocal.app.ui.components.StatusPill
import com.mcplocal.app.ui.components.Tone
import com.mcplocal.app.ui.theme.AppSpacing
import com.mcplocal.app.ui.theme.LocalReducedMotion
import kotlinx.coroutines.delay

private const val PRIVACY_NOTE =
    "Memories stay on this phone, encrypted. They are never uploaded. Your assistant saves things you ask it to remember; you can also add, edit or delete any of them here."

private val CATEGORY_LABELS = listOf("Fact", "Preference", "Lesson")

private fun categoryLabel(category: String): String = when (category.lowercase()) {
    "fact" -> "Fact"
    "preference" -> "Preference"
    "learning" -> "Lesson"
    else -> category.replaceFirstChar { it.uppercase() }
}

private fun usedLabel(hits: Int): String = when (hits) {
    0 -> "never used yet"
    1 -> "used once"
    else -> "used $hits times"
}

/**
 * Memory page: everything the assistant remembers long-term. Searchable, with add / edit / delete
 * (delete has Undo), export, and a confirmed "Forget all". Built to stay smooth with thousands
 * of entries (lazy list with stable keys; only visible rows compose).
 */
@Composable
fun MemoryPage(viewModel: MemoryViewModel, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val focusManager = LocalFocusManager.current
    val context = LocalContext.current
    val memories by viewModel.memories.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var confirmForgetAll by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var editingId by rememberSaveable { mutableStateOf<Long?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var undo by remember { mutableStateOf<Memory?>(null) }
    val reduced = LocalReducedMotion.current

    LaunchedEffect(undo) {
        if (undo != null) {
            delay(6_000)
            undo = null
        }
    }

    val editing = editingId?.let { id -> memories.firstOrNull { it.createdAt == id } }

    Column(modifier.fillMaxSize()) {
        PageTopBar(
            title = "Memory",
            onBack = onBack,
            actions = {
                IconButton(onClick = { adding = true }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.Add, contentDescription = "Add a memory")
                }
                if (memories.isNotEmpty()) {
                    Box {
                        IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(48.dp)) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = "More options")
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("Export as text") },
                                onClick = {
                                    menuOpen = false
                                    val send = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_SUBJECT, "My assistant's memories")
                                        putExtra(Intent.EXTRA_TEXT, viewModel.exportText())
                                    }
                                    runCatching { context.startActivity(Intent.createChooser(send, "Export memories")) }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Forget all", color = MaterialTheme.colorScheme.error) },
                                onClick = {
                                    menuOpen = false
                                    confirmForgetAll = true
                                },
                            )
                        }
                    }
                }
            },
        )

        if (memories.isEmpty()) {
            Column(Modifier.weight(1f)) {
                Text(
                    PRIVACY_NOTE,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = AppSpacing.md + AppSpacing.xs, vertical = AppSpacing.sm),
                )
                EmptyState(
                    icon = Icons.Outlined.MemoryIcon,
                    title = "Nothing remembered yet",
                    body = "Tell your assistant something about yourself, like \"remember that I'm a nurse\", and it will keep it here. Or add one yourself.",
                    modifier = Modifier.padding(top = AppSpacing.md),
                    action = { PrimaryButton(text = "Add a memory", icon = Icons.Outlined.Add, onClick = { adding = true }, modifier = Modifier) },
                )
            }
        } else {
            val trimmed = query.trim()
            val visible = remember(memories, trimmed) {
                if (trimmed.isEmpty()) {
                    memories
                } else {
                    memories.filter { it.content.contains(trimmed, ignoreCase = true) || it.category.contains(trimmed, ignoreCase = true) }
                }
            }
            val coreCount = remember(memories) { memories.count { it.hitCount >= MemoryRepository.PROMOTION_HITS } }

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = AppSpacing.md, end = AppSpacing.md, bottom = AppSpacing.xl),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
            ) {
                item(key = "privacy") {
                    Text(
                        PRIVACY_NOTE,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = AppSpacing.xs, vertical = AppSpacing.xs),
                    )
                }
                item(key = "search") {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Search ${memories.size} memories") },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(onClick = { query = "" }, modifier = Modifier.size(48.dp)) {
                                    Icon(Icons.Outlined.Close, contentDescription = "Clear search")
                                }
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                        shape = MaterialTheme.shapes.medium,
                        colors = OutlinedTextFieldDefaults.colors(
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        ),
                    )
                }
                item(key = "summary") {
                    Text(
                        "${memories.size} saved · $coreCount always remembered. A memory your assistant has used ${MemoryRepository.PROMOTION_HITS} or more times becomes \"always remembered\" and is included in every conversation.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = AppSpacing.xs, vertical = AppSpacing.xs),
                    )
                }
                if (visible.isEmpty()) {
                    item(key = "noMatch") {
                        Text(
                            "No memory matches \"$trimmed\".",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = AppSpacing.md, start = AppSpacing.xs),
                        )
                    }
                }
                items(visible, key = { it.createdAt }) { memory ->
                    MemoryItem(
                        memory = memory,
                        onEdit = { editingId = memory.createdAt },
                        onDelete = {
                            undo = memory
                            viewModel.delete(memory)
                        },
                        modifier = if (reduced) Modifier else Modifier.animateItem(),
                    )
                }
            }
        }

        undo?.let { deleted ->
            InlineNotice(
                text = "Memory deleted",
                actionLabel = "Undo",
                onAction = {
                    viewModel.restore(deleted)
                    undo = null
                },
                onDismiss = { undo = null },
                modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = AppSpacing.sm),
            )
        }
    }

    if (adding) {
        MemoryEditDialog(
            title = "Add a memory",
            initial = null,
            isDuplicate = { viewModel.isDuplicate(it) },
            onSave = { text, category ->
                viewModel.add(text, category)
                adding = false
            },
            onDismiss = { adding = false },
        )
    }
    editing?.let { memory ->
        MemoryEditDialog(
            title = "Edit memory",
            initial = memory,
            isDuplicate = { viewModel.isDuplicate(it, ignoring = memory) },
            onSave = { text, category ->
                viewModel.edit(memory, text, category)
                editingId = null
            },
            onDismiss = { editingId = null },
        )
    }

    if (confirmForgetAll) {
        ConfirmDialog(
            title = "Forget everything?",
            text = "All ${memories.size} memories will be deleted from this phone. Your assistant will no longer know these things about you. This can't be undone.",
            confirmLabel = "Forget all",
            destructive = true,
            onConfirm = {
                confirmForgetAll = false
                viewModel.clearAll()
            },
            onDismiss = { confirmForgetAll = false },
        )
    }
}

@Composable
private fun MemoryEditDialog(
    title: String,
    initial: Memory?,
    isDuplicate: (String) -> Boolean,
    onSave: (text: String, category: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(initial?.content.orEmpty()) }
    var categoryIndex by rememberSaveable {
        mutableStateOf(MemoryRepository.CATEGORIES.indexOf(initial?.category).coerceAtLeast(0))
    }
    val trimmed = text.trim()
    val duplicate = trimmed.isNotEmpty() && isDuplicate(trimmed)
    val canSave = trimmed.isNotEmpty() && !duplicate

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.take(MemoryRepository.MAX_CONTENT_CHARS) },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("What should it remember?") },
                    placeholder = { Text("For example: I'm allergic to peanuts") },
                    isError = duplicate,
                    supportingText = {
                        Text(if (duplicate) "You already have this memory." else "${text.length} / ${MemoryRepository.MAX_CONTENT_CHARS}")
                    },
                    minLines = 3,
                    maxLines = 6,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                )
                SegmentedChoice(
                    options = CATEGORY_LABELS,
                    selectedIndex = categoryIndex,
                    onSelect = { categoryIndex = it },
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(trimmed, MemoryRepository.CATEGORIES[categoryIndex]) },
                enabled = canSave,
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun MemoryItem(memory: Memory, onEdit: () -> Unit, onDelete: () -> Unit, modifier: Modifier = Modifier) {
    val isCore = memory.hitCount >= MemoryRepository.PROMOTION_HITS
    AppCard(modifier = modifier.fillMaxWidth(), onClick = onEdit) {
        Row(
            Modifier.padding(start = AppSpacing.md, top = AppSpacing.sm, bottom = AppSpacing.sm, end = AppSpacing.xs),
            verticalAlignment = Alignment.Top,
        ) {
            Column(Modifier.weight(1f).padding(top = AppSpacing.sm)) {
                Text(memory.content, style = MaterialTheme.typography.bodyLarge)
                Row(
                    Modifier.padding(top = AppSpacing.sm),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (isCore) StatusPill("Always remembered", tone = Tone.Positive)
                    Text(
                        "${categoryLabel(memory.category)} · ${usedLabel(memory.hitCount)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
            }
            IconButton(onClick = onDelete, modifier = Modifier.size(48.dp)) {
                Icon(
                    Icons.Outlined.Delete,
                    contentDescription = "Delete memory: ${memory.content.take(40)}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
