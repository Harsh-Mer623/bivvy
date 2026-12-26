package com.mcplocal.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mcplocal.app.ui.theme.AppSpacing

/**
 * Shared shell for every "something wants permission" moment — a tool call, a
 * server borrowing the model, a server asking a question. Same layout every
 * time so a trust decision is recognisable at a glance:
 *
 *   icon tile → title → source pill → one plain sentence → detail → stacked buttons
 *
 * Callers put the detail and buttons in [content]; buttons should be
 * [PrimaryButton] (the expected, safe action), [SecondaryButton], then
 * [QuietButton] — stacked, full width, in that order.
 */
@Composable
fun TrustDialog(
    icon: ImageVector,
    title: String,
    sourceBadge: String,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    dismissOnClickOutside: Boolean = true,
    scrollable: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    // Capped by the actual window, not a fixed number: at 200% font or in landscape the buttons
    // must stay reachable by scrolling instead of running off-screen.
    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.9f).dp
    Dialog(onDismissRequest = onDismissRequest, properties = DialogProperties(dismissOnClickOutside = dismissOnClickOutside)) {
        Surface(modifier, shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(
                Modifier
                    .heightIn(max = maxHeight)
                    .then(if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                    .padding(AppSpacing.lg),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
            ) {
                IconTile(icon, size = 52.dp, accent = true)
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = AppSpacing.xs).semantics { heading() },
                )
                StatusPill(sourceBadge, dot = false)
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
                content()
            }
        }
    }
}
