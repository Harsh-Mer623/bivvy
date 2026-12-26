package com.mcplocal.app.ui.chat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cloud
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.mcplocal.app.ui.components.PrimaryButton
import com.mcplocal.app.ui.components.QuietButton
import com.mcplocal.app.ui.components.SecondaryButton
import com.mcplocal.app.ui.components.TrustDialog
import com.mcplocal.app.ui.theme.AppSpacing

/**
 * Permission prompt for one tool call. The tool's source (built-in vs. a
 * named MCP server) is unmissable before the user decides, and the three
 * choices read as a clear hierarchy: Allow once is the expected action,
 * Always allow is secondary, Deny is available but quiet.
 */
@Composable
fun ApprovalDialog(pending: PendingApproval, onDecision: (ApprovalDecision) -> Unit) {
    val isMcp = pending.source != "Built-in"
    val label = com.mcplocal.app.data.ToolApprovalStore.describe(pending.toolName)
    TrustDialog(
        icon = if (isMcp) Icons.Outlined.Cloud else Icons.Outlined.PhoneAndroid,
        title = label.title,
        sourceBadge = if (isMcp) "From ${pending.source}" else "Built in",
        subtitle = label.detail ?: "The assistant wants to do this. Allow it?",
        onDismissRequest = { onDecision(ApprovalDecision.DENY) },
        // A stray tap beside the dialog must not silently deny a request; Back and the Deny button still do.
        dismissOnClickOutside = false,
    ) {
        if (pending.argumentsSummary.isNotBlank()) {
            Text(
                text = pending.argumentsSummary,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = AppSpacing.sm)
                    .clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                    .heightIn(max = 144.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(AppSpacing.sm),
            )
        }
        PrimaryButton(
            "Allow once",
            onClick = { onDecision(ApprovalDecision.ALLOW_ONCE) },
            modifier = Modifier.fillMaxWidth().padding(top = AppSpacing.md),
        )
        SecondaryButton("Always allow", onClick = { onDecision(ApprovalDecision.ALWAYS_ALLOW) })
        QuietButton("Deny", onClick = { onDecision(ApprovalDecision.DENY) })
    }
}
