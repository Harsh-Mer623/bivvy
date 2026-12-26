package com.mcplocal.app.ui.mcp

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.QuestionAnswer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mcplocal.app.mcp.interaction.ElicitationAnswer
import com.mcplocal.app.mcp.interaction.ElicitationField
import com.mcplocal.app.mcp.interaction.ElicitationValidation
import com.mcplocal.app.mcp.interaction.McpInteraction
import com.mcplocal.app.mcp.interaction.McpInteractionBroker
import com.mcplocal.app.mcp.interaction.SamplingDecision
import com.mcplocal.app.mcp.interaction.formatHint
import com.mcplocal.app.mcp.interaction.validateElicitationInput
import com.mcplocal.app.ui.components.InlineNotice
import com.mcplocal.app.ui.components.PrimaryButton
import com.mcplocal.app.ui.components.QuietButton
import com.mcplocal.app.ui.components.SecondaryButton
import com.mcplocal.app.ui.components.StatusDot
import com.mcplocal.app.ui.components.Tone
import com.mcplocal.app.ui.components.TrustDialog
import com.mcplocal.app.ui.theme.AppSpacing
import com.mcplocal.app.ui.theme.LocalReducedMotion
import com.mcplocal.app.ui.theme.Springs
import io.modelcontextprotocol.kotlin.sdk.types.StringSchemaFormat

/**
 * Shows whatever an MCP server is currently waiting on the user for (see
 * [McpInteractionBroker]) and a small banner while a server is using the
 * on-device model. Placed once at the app root, above every tab, because a
 * server can ask while the user is on any screen.
 */
@Composable
fun McpInteractionHost(broker: McpInteractionBroker, modifier: Modifier = Modifier) {
    val current by broker.current.collectAsStateWithLifecycle()
    val samplingServers by broker.activeSamplingServers.collectAsStateWithLifecycle()
    val reduced = LocalReducedMotion.current

    // Remembers the last names so the banner keeps its text while it fades away.
    var lastServers by remember { mutableStateOf(samplingServers) }
    if (samplingServers.isNotEmpty()) lastServers = samplingServers
    AnimatedVisibility(
        visible = samplingServers.isNotEmpty(),
        modifier = modifier,
        enter = if (reduced) fadeIn() else slideInVertically(Springs.offset) { -it } + fadeIn(Springs.effect()),
        exit = if (reduced) fadeOut() else slideOutVertically(Springs.exit()) { -it } + fadeOut(Springs.exit()),
    ) {
        ModelInUseBanner(serverNames = lastServers)
    }

    when (val interaction = current) {
        null -> Unit
        is McpInteraction.SamplingApproval -> SamplingApprovalDialog(
            request = interaction,
            onDecision = { broker.answerSampling(interaction.id, it) },
        )
        is McpInteraction.Elicitation -> ElicitationDialog(
            request = interaction,
            onAnswer = { broker.answerElicitation(interaction.id, it) },
        )
    }
}

/** Compact, neutral "a connection is using your model" notice. Pulses only while it is active. */
@Composable
private fun ModelInUseBanner(serverNames: List<String>, modifier: Modifier = Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .statusBarsPadding()
            .padding(horizontal = AppSpacing.md, vertical = AppSpacing.sm)
            // Announced to TalkBack when it appears: a connection is using the model right now.
            .semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
            modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = AppSpacing.sm),
        ) {
            StatusDot(color = MaterialTheme.colorScheme.primary, pulsing = true)
            Text(
                "${serverNames.distinct().joinToString()} is using the AI model on this phone",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 3,
            )
        }
    }
}

/** A connection asks to borrow the on-device model. Plain words, source first; a stray tap outside means nothing. */
@Composable
private fun SamplingApprovalDialog(
    request: McpInteraction.SamplingApproval,
    onDecision: (SamplingDecision) -> Unit,
) {
    TrustDialog(
        icon = Icons.Outlined.Memory,
        title = "Let ${request.serverName} use your AI?",
        sourceBadge = "From ${request.serverName}",
        subtitle = "This connection wants your phone's AI model to write a reply to the text below.",
        onDismissRequest = { onDecision(SamplingDecision.DENY) },
        // A stray tap outside must not decide for the user (it would count as "deny" and break the task).
        dismissOnClickOutside = false,
        scrollable = true,
    ) {
        Text(
            text = request.preview.ifBlank { "(no text)" },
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
        Text(
            text = "Runs privately on this phone and writes up to ${request.maxOutputTokens} tokens. " +
                "The reply goes to ${request.serverName}, not into your chat. " +
                "No answer within ${McpInteractionBroker.DEFAULT_ANSWER_TIMEOUT.inWholeMinutes} minutes counts as Deny.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PrimaryButton(
            "Allow once",
            onClick = { onDecision(SamplingDecision.ALLOW_ONCE) },
            modifier = Modifier.fillMaxWidth().padding(top = AppSpacing.md),
        )
        SecondaryButton(
            "Always allow ${request.serverName}",
            onClick = { onDecision(SamplingDecision.ALWAYS_ALLOW_SERVER) },
        )
        Text(
            "You can change \u201CAlways allow\u201D later in Settings \u2192 Permissions.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        QuietButton("Deny", onClick = { onDecision(SamplingDecision.DENY) })
    }
}

/**
 * A form generated from the server's schema. Not dismissable by tapping outside: losing a
 * half-filled form to a stray tap is worse than one extra tap. Back cancels (the server is told
 * "dismissed"); "No thanks" declines. The title is ours; the server's own words are shown as a
 * quote under it because they are untrusted text.
 */
@Composable
private fun ElicitationDialog(
    request: McpInteraction.Elicitation,
    onAnswer: (ElicitationAnswer) -> Unit,
) {
    val values = remember(request.id) {
        mutableStateMapOf<String, String>().apply { request.fields.forEach { put(it.key, it.initialValue) } }
    }
    var errors by remember(request.id) { mutableStateOf(emptyMap<String, String>()) }

    fun submit() {
        when (val result = validateElicitationInput(request.fields, values.toMap())) {
            is ElicitationValidation.Valid -> onAnswer(ElicitationAnswer.Submit(result.content))
            is ElicitationValidation.Invalid -> errors = result.errors
        }
    }

    TrustDialog(
        icon = Icons.Outlined.QuestionAnswer,
        title = "${request.serverName} has a question",
        sourceBadge = "From ${request.serverName}",
        onDismissRequest = { onAnswer(ElicitationAnswer.Cancel) },
        dismissOnClickOutside = false,
        scrollable = true,
    ) {
        Text(
            text = "\u201C${request.message.trim().ifEmpty { "(no message)" }}\u201D",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
        )
        InlineNotice(
            text = "This question comes from ${request.serverName}, not from your assistant. " +
                "Never enter passwords or other secrets here.",
            tone = Tone.Warning,
            modifier = Modifier.padding(top = AppSpacing.xs),
        )

        Column(
            verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
            modifier = Modifier.fillMaxWidth().padding(top = AppSpacing.sm),
        ) {
            request.fields.forEachIndexed { index, field ->
                FieldInput(
                    field = field,
                    value = values[field.key].orEmpty(),
                    error = errors[field.key],
                    isLast = index == request.fields.lastIndex,
                    onValueChange = {
                        values[field.key] = it
                        errors = errors - field.key
                    },
                )
            }
        }

        Text(
            "No answer within ${McpInteractionBroker.DEFAULT_ANSWER_TIMEOUT.inWholeMinutes} minutes dismisses this question.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = AppSpacing.xs),
        )
        PrimaryButton(
            if (request.fields.isEmpty()) "OK" else "Send answer",
            onClick = ::submit,
            modifier = Modifier.fillMaxWidth().padding(top = AppSpacing.sm),
        )
        QuietButton("No thanks", onClick = { onAnswer(ElicitationAnswer.Decline) })
    }
}

@Composable
private fun FieldInput(
    field: ElicitationField,
    value: String,
    error: String?,
    isLast: Boolean,
    onValueChange: (String) -> Unit,
) {
    val focusManager = LocalFocusManager.current
    val label = if (field.required) "${field.label} *" else field.label
    when (field) {
        is ElicitationField.Toggle -> Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(value = value.toBoolean(), role = Role.Switch, onValueChange = { onValueChange(it.toString()) }),
        ) {
            Column(Modifier.weight(1f).padding(end = AppSpacing.sm)) {
                Text(label, style = MaterialTheme.typography.bodyMedium)
                field.description?.let { HelperText(it) }
            }
            com.mcplocal.app.ui.components.OnOffWord(value.toBoolean())
        }

        is ElicitationField.Choice -> Column(Modifier.fillMaxWidth()) {
            Text(label, style = MaterialTheme.typography.bodyMedium)
            field.description?.let { HelperText(it) }
            field.options.forEach { option ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .selectable(
                            selected = value == option.value,
                            onClick = { onValueChange(option.value) },
                            role = Role.RadioButton,
                        ),
                ) {
                    RadioButton(selected = value == option.value, onClick = null)
                    Text(option.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = AppSpacing.sm))
                }
            }
            error?.let { ErrorText(it) }
        }

        is ElicitationField.Text, is ElicitationField.WholeNumber, is ElicitationField.Decimal -> {
            val format = (field as? ElicitationField.Text)?.format
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                label = { Text(label) },
                placeholder = format?.let { { Text(formatHint(it)) } },
                supportingText = (error ?: field.description)?.let { { Text(it) } },
                isError = error != null,
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                keyboardOptions = KeyboardOptions(
                    keyboardType = keyboardTypeFor(field, format),
                    imeAction = if (isLast) ImeAction.Done else ImeAction.Next,
                ),
                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private fun keyboardTypeFor(field: ElicitationField, format: StringSchemaFormat?): KeyboardType = when {
    field is ElicitationField.WholeNumber -> KeyboardType.Number
    field is ElicitationField.Decimal -> KeyboardType.Decimal
    format == StringSchemaFormat.Email -> KeyboardType.Email
    format == StringSchemaFormat.Uri -> KeyboardType.Uri
    else -> KeyboardType.Text
}

@Composable
private fun HelperText(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ErrorText(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
}
