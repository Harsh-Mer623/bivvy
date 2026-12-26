package com.mcplocal.app.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AutoDelete
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mcplocal.app.ui.components.ConfirmDialog
import com.mcplocal.app.ui.components.GroupDivider
import com.mcplocal.app.ui.components.ListRow
import com.mcplocal.app.ui.components.PageTopBar
import com.mcplocal.app.ui.components.RowGroup
import com.mcplocal.app.ui.components.SectionHeader
import com.mcplocal.app.ui.memory.MemoryViewModel
import com.mcplocal.app.ui.soul.SoulViewModel
import com.mcplocal.app.ui.theme.AppSpacing

private enum class DataAction(val title: String, val body: String, val confirm: String) {
    ClearChat(
        "Clear chat history?",
        "The current conversation is deleted from this phone. Memories and settings stay.",
        "Clear chat",
    ),
    ForgetMemories(
        "Forget all memories?",
        "Everything your assistant remembers about you is deleted from this phone. This can't be undone.",
        "Forget all",
    ),
    ResetPersonality(
        "Reset personality?",
        "Goes back to the default style and removes your own instructions.",
        "Reset",
    ),
    ResetSettings(
        "Reset settings?",
        "Web access, check-ins and conversation length go back to their defaults, and every tool asks first again " +
            "(except the built-in safe ones). Chats, memories and models stay.",
        "Reset settings",
    ),
    EraseAll(
        "Erase all my data?",
        "Deletes your chat history and memories, resets your personality, settings and tool approvals. " +
            "Downloaded models and connections are kept. This can't be undone.",
        "Erase everything",
    ),
}

/**
 * "Your data": how much room each kind of data takes, plus the destructive actions — each one
 * clearly separated from the sizes and behind a confirmation.
 */
@Composable
internal fun DataPage(
    settingsViewModel: SettingsViewModel,
    memoryViewModel: MemoryViewModel,
    soulViewModel: SoulViewModel,
    onClearChat: (() -> Unit)?,
    onOpenModels: (() -> Unit)?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val storage by settingsViewModel.storage.collectAsStateWithLifecycle()
    val memories by memoryViewModel.memories.collectAsStateWithLifecycle()
    var pending by rememberSaveable { mutableStateOf<DataAction?>(null) }

    LaunchedEffect(Unit) { settingsViewModel.refreshStorage() }

    Column(modifier.fillMaxSize()) {
        PageTopBar(title = "Your data", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Text(
                "Everything lives on this phone. Nothing here is uploaded.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = AppSpacing.md + AppSpacing.xs, vertical = AppSpacing.sm),
            )

            SectionHeader("Space used")
            RowGroup {
                ListRow(
                    title = "Models",
                    subtitle = if (onOpenModels != null) "Delete models you no longer use in the Models tab" else "The AI models you downloaded",
                    icon = Icons.Outlined.Memory,
                    trailing = {
                        SizeLabel(sizeText(storage?.models))
                        if (onOpenModels != null) Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    },
                    onClick = onOpenModels,
                )
                GroupDivider()
                ListRow(title = "Chat history", subtitle = "The current conversation", icon = Icons.Outlined.ChatBubbleOutline, trailing = { SizeLabel(sizeText(storage?.chat)) })
                GroupDivider()
                ListRow(
                    title = "Memories",
                    subtitle = plural(memories.size, "memory", "memories"),
                    icon = Icons.Outlined.Psychology,
                    trailing = { SizeLabel(sizeText(storage?.memory)) },
                )
                if ((storage?.linuxTools ?: 0L) > 0L) {
                    GroupDivider()
                    ListRow(
                        title = "Linux tools",
                        subtitle = "Optional environment for running commands",
                        icon = Icons.Outlined.Terminal,
                        trailing = { SizeLabel(sizeText(storage?.linuxTools)) },
                    )
                }
                GroupDivider()
                ListRow(title = "Total", icon = Icons.Outlined.Storage, trailing = { SizeLabel(sizeText(storage?.total)) })
            }

            SectionHeader("Clear")
            RowGroup {
                if (onClearChat != null) {
                    ListRow(
                        title = "Clear chat history",
                        subtitle = "Start fresh. Memories stay.",
                        icon = Icons.Outlined.AutoDelete,
                        onClick = { pending = DataAction.ClearChat },
                    )
                    GroupDivider()
                }
                ListRow(
                    title = "Forget all memories",
                    subtitle = if (memories.isEmpty()) "Nothing to forget yet" else "Deletes ${plural(memories.size, "memory", "memories")}",
                    icon = Icons.Outlined.Psychology,
                    enabled = memories.isNotEmpty(),
                    onClick = { pending = DataAction.ForgetMemories },
                )
                GroupDivider()
                ListRow(
                    title = "Reset personality",
                    subtitle = "Back to the default style",
                    icon = Icons.Outlined.RestartAlt,
                    onClick = { pending = DataAction.ResetPersonality },
                )
                GroupDivider()
                ListRow(
                    title = "Reset settings",
                    subtitle = "Defaults for web access, check-ins, length and tool approvals",
                    icon = Icons.Outlined.RestartAlt,
                    onClick = { pending = DataAction.ResetSettings },
                )
            }

            SectionHeader("Erase")
            RowGroup {
                ListRow(
                    title = "Erase all my data",
                    subtitle = "Chat, memories, personality, settings. Keeps downloaded models.",
                    icon = Icons.Outlined.DeleteForever,
                    titleColor = MaterialTheme.colorScheme.error,
                    onClick = { pending = DataAction.EraseAll },
                )
            }
            Spacer(Modifier.height(AppSpacing.xl))
        }
    }

    pending?.let { action ->
        ConfirmDialog(
            title = action.title,
            text = action.body,
            confirmLabel = action.confirm,
            destructive = true,
            onConfirm = {
                pending = null
                when (action) {
                    DataAction.ClearChat -> onClearChat?.invoke()
                    DataAction.ForgetMemories -> memoryViewModel.clearAll()
                    DataAction.ResetPersonality -> soulViewModel.resetAndSave()
                    DataAction.ResetSettings -> settingsViewModel.resetSettings()
                    DataAction.EraseAll -> {
                        onClearChat?.invoke()
                        memoryViewModel.clearAll()
                        soulViewModel.resetAndSave()
                        settingsViewModel.resetSettings()
                    }
                }
                settingsViewModel.refreshStorage()
            },
            onDismiss = { pending = null },
        )
    }
}

private fun sizeText(bytes: Long?): String = if (bytes == null) "…" else formatBytes(bytes)

/** Trailing size label. */
@Composable
private fun SizeLabel(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
