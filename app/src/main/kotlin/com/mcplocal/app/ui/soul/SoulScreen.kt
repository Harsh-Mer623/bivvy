package com.mcplocal.app.ui.soul

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Spa
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mcplocal.app.data.SoulPreset
import com.mcplocal.app.data.SoulStore
import com.mcplocal.app.ui.components.ConfirmDialog
import com.mcplocal.app.ui.components.GroupDivider
import com.mcplocal.app.ui.components.InlineNotice
import com.mcplocal.app.ui.components.ListRow
import com.mcplocal.app.ui.components.PageTopBar
import com.mcplocal.app.ui.components.PrimaryButton
import com.mcplocal.app.ui.components.QuietButton
import com.mcplocal.app.ui.components.RowGroup
import com.mcplocal.app.ui.components.SectionHeader
import com.mcplocal.app.ui.components.Tone
import com.mcplocal.app.ui.theme.AppSpacing
import java.util.Locale

/** Short ideas a person can tap to add to their own instructions. */
private val STARTERS = listOf(
    "Call me by name" to "Call me by my first name when you know it.",
    "Reply in my language" to "Always reply in the language I write in.",
    "Keep it short" to "Keep answers under three sentences unless I ask for more.",
    "Explain simply" to "Explain things in plain words, without jargon.",
    "Ask before guessing" to "If my request is unclear, ask one short question before answering.",
)

/**
 * Personality page: pick a style, optionally add your own instructions, then Save.
 *
 * The built-in rules (be honest, use tools, ask permission) are always kept — the text box
 * only adds to them, so a typo can't break the assistant. Leaving with unsaved changes asks first.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun PersonalityPage(viewModel: SoulViewModel, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val matched = state.draftPresetName
    val nearLimit = state.extra.length >= SoulStore.MAX_CUSTOM_CHARS * 4 / 5

    fun requestBack() {
        if (state.dirty) confirmDiscard = true else onBack()
    }
    BackHandler(enabled = state.dirty) { confirmDiscard = true }

    Column(modifier.fillMaxSize()) {
        PageTopBar(title = "Personality", onBack = ::requestBack)
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Text(
                "Your assistant reads this before every conversation. It changes how it talks, not what it can do or what it knows. " +
                    "Changes apply from your next message.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = AppSpacing.md + AppSpacing.xs, vertical = AppSpacing.sm),
            )

            if (state.dirty) {
                InlineNotice(
                    text = "You have unsaved changes. Tap Save below to use them.",
                    tone = Tone.Warning,
                    modifier = Modifier.padding(horizontal = AppSpacing.md).padding(bottom = AppSpacing.xs),
                )
            }

            SectionHeader("Style")
            RowGroup(Modifier.selectableGroup()) {
                SoulStore.PRESETS.forEachIndexed { index, preset ->
                    if (index > 0) GroupDivider()
                    val selected = matched == preset.name
                    ListRow(
                        title = preset.name,
                        subtitle = describe(preset),
                        icon = iconFor(preset.name),
                        modifier = Modifier.selectable(
                            selected = selected,
                            role = Role.RadioButton,
                            onClick = { viewModel.onPresetSelected(preset) },
                        ),
                        trailing = { RadioButton(selected = selected, onClick = null) },
                    )
                }
                GroupDivider()
                ListRow(
                    title = "Custom",
                    subtitle = "Your own instructions, written below",
                    icon = Icons.Outlined.Edit,
                    modifier = Modifier.selectable(
                        selected = matched == null,
                        role = Role.RadioButton,
                        onClick = { focus.requestFocus() },
                    ),
                    trailing = { RadioButton(selected = matched == null, onClick = null) },
                )
            }

            SectionHeader("Your own instructions")
            if (state.replacesBase) {
                InlineNotice(
                    text = "These instructions replace the built-in rules (an older setting). Pick a style or reset to bring the rules back.",
                    tone = Tone.Warning,
                    modifier = Modifier.padding(horizontal = AppSpacing.md).padding(bottom = AppSpacing.sm),
                )
            }
            OutlinedTextField(
                value = state.extra,
                onValueChange = viewModel::onExtraChange,
                modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.md).focusRequester(focus),
                label = { Text("Extra instructions") },
                placeholder = { Text("For example: \"Call me Sam. Keep answers short.\"") },
                isError = nearLimit,
                supportingText = {
                    Text(
                        "${state.extra.length.formatted()} / ${SoulStore.MAX_CUSTOM_CHARS.formatted()} · " +
                            if (nearLimit) "almost full — long instructions leave less room for the conversation" else "longer text leaves less room in each conversation",
                    )
                },
                minLines = 5,
                maxLines = 12,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                shape = MaterialTheme.shapes.medium,
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
            )
            Text(
                "Ideas — tap to add",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = AppSpacing.md + AppSpacing.xs, top = AppSpacing.md, bottom = AppSpacing.xs),
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.md),
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
            ) {
                STARTERS.forEach { (label, sentence) ->
                    AssistChip(
                        onClick = { viewModel.onExtraChange(appendLine(state.extra, sentence)) },
                        label = { Text(label) },
                    )
                }
            }
            Text(
                "The built-in rules always stay: be honest, use tools only when useful, and ask before doing anything that needs your permission.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = AppSpacing.md + AppSpacing.xs, vertical = AppSpacing.md),
            )
            Spacer(Modifier.height(AppSpacing.md))
        }

        Column(Modifier.fillMaxWidth().padding(horizontal = AppSpacing.md, vertical = AppSpacing.sm)) {
            PrimaryButton(
                text = when {
                    state.justSaved && !state.dirty -> "Saved"
                    state.dirty -> "Save changes"
                    else -> "Save"
                },
                icon = if (state.justSaved && !state.dirty) Icons.Outlined.Check else null,
                onClick = viewModel::save,
                enabled = state.canSave,
            )
            if (!state.dirty && !state.justSaved) {
                Text(
                    "Nothing to save yet. Pick a style or edit the instructions.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = AppSpacing.xs),
                )
            }
            if (state.draftSoul.trim() != SoulStore.DEFAULT_SOUL) {
                QuietButton(text = "Reset to default", onClick = viewModel::resetToDefault)
            }
        }
    }

    if (confirmDiscard) {
        ConfirmDialog(
            title = "Discard changes?",
            text = "Your personality changes haven't been saved.",
            confirmLabel = "Discard",
            destructive = true,
            onConfirm = {
                confirmDiscard = false
                viewModel.discard()
                onBack()
            },
            onDismiss = { confirmDiscard = false },
        )
    }
}

private fun Int.formatted(): String = String.format(Locale.getDefault(), "%,d", this)

/** Adds [sentence] on its own line, unless it is already there. */
internal fun appendLine(current: String, sentence: String): String {
    if (current.contains(sentence)) return current
    val base = current.trimEnd()
    return if (base.isEmpty()) sentence else "$base\n$sentence"
}

private fun describe(preset: SoulPreset): String =
    preset.description.ifBlank { preset.prompt.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty() }

private fun iconFor(presetName: String): ImageVector = when {
    presetName.contains("Short", ignoreCase = true) -> Icons.Outlined.Bolt
    presetName.contains("Tutor", ignoreCase = true) -> Icons.Outlined.School
    presetName.contains("Creative", ignoreCase = true) || presetName.contains("Writer", ignoreCase = true) -> Icons.Outlined.Palette
    else -> Icons.Outlined.Spa
}
