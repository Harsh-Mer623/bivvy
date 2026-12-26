package com.mcplocal.app.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mcplocal.app.data.ToolApprovalStore
import com.mcplocal.app.ui.components.ConfirmDialog
import com.mcplocal.app.ui.components.EmptyState
import com.mcplocal.app.ui.components.GroupDivider
import com.mcplocal.app.ui.components.ListRow
import com.mcplocal.app.ui.components.PageTopBar
import com.mcplocal.app.ui.components.QuietButton
import com.mcplocal.app.ui.components.RowGroup
import com.mcplocal.app.ui.components.SecondaryButton
import com.mcplocal.app.ui.components.SectionHeader
import com.mcplocal.app.ui.components.SwitchRow
import com.mcplocal.app.ui.theme.AppSpacing

/**
 * Review which tools run without asking. Built-in low-risk tools start allowed and have a switch;
 * anything the person chose "Always allow" for (including connection tools) is listed with
 * "Ask again". Nothing here is destructive: turning a tool off only means it asks next time.
 */
@Composable
internal fun ToolApprovalsPage(viewModel: SettingsViewModel, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var confirmAll by rememberSaveable { mutableStateOf(false) }

    val defaults = remember {
        ToolApprovalStore.DEFAULT_PRE_APPROVED.sortedBy { ToolApprovalStore.describe(it).title.lowercase() }
    }
    val userAllowed = remember(state.alwaysAllowedTools) {
        state.alwaysAllowedTools.filter { it !in ToolApprovalStore.DEFAULT_PRE_APPROVED }
            .sortedBy { ToolApprovalStore.describe(it).title.lowercase() }
    }
    val anyAllowed = state.alwaysAllowedTools.isNotEmpty()

    Column(modifier.fillMaxSize()) {
        PageTopBar(title = "Allowed tools", onBack = onBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Text(
                "Before your assistant uses a tool it can ask you first. These are the tools you've let run without asking. " +
                    "Turning one off just means it asks again next time.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = AppSpacing.md + AppSpacing.xs, vertical = AppSpacing.sm),
            )

            SectionHeader("Built in · allowed by default")
            Text(
                "Small actions that stay on your phone.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = AppSpacing.md + AppSpacing.xs, end = AppSpacing.md, bottom = AppSpacing.sm),
            )
            RowGroup {
                defaults.forEachIndexed { index, key ->
                    if (index > 0) GroupDivider()
                    val label = ToolApprovalStore.describe(key)
                    SwitchRow(
                        title = label.title,
                        subtitle = label.detail,
                        checked = key in state.alwaysAllowedTools,
                        onCheckedChange = { viewModel.setToolAllowed(key, it) },
                    )
                }
            }

            SectionHeader("Allowed by you")
            if (userAllowed.isEmpty()) {
                EmptyState(
                    icon = Icons.Outlined.Shield,
                    title = "Nothing yet",
                    body = "When a tool asks and you choose \"Always allow\", it shows up here so you can take it back.",
                )
            } else {
                RowGroup {
                    userAllowed.forEachIndexed { index, key ->
                        if (index > 0) GroupDivider()
                        val label = ToolApprovalStore.describe(key)
                        ListRow(
                            title = label.title,
                            subtitle = label.detail,
                            icon = Icons.Outlined.Shield,
                            trailing = {
                                QuietButton(
                                    text = "Ask again",
                                    onClick = { viewModel.setToolAllowed(key, false) },
                                    modifier = Modifier.semantics { contentDescription = "Ask again before using ${label.title}" },
                                )
                            },
                        )
                    }
                }
            }

            if (anyAllowed) {
                SecondaryButton(
                    text = "Ask again for everything",
                    onClick = { confirmAll = true },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.md, vertical = AppSpacing.lg),
                )
            }
            Spacer(Modifier.height(AppSpacing.xl))
        }
    }

    if (confirmAll) {
        ConfirmDialog(
            title = "Ask before every tool?",
            text = "All ${state.alwaysAllowedTools.size} tools above, including the built-in ones, will ask for your OK each time they run. " +
                "You can allow them again later.",
            confirmLabel = "Ask every time",
            onConfirm = {
                confirmAll = false
                viewModel.revokeAll(state.alwaysAllowedTools.toList())
            },
            onDismiss = { confirmAll = false },
        )
    }
}
