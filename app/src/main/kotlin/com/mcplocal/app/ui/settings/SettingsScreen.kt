package com.mcplocal.app.ui.settings

import android.Manifest
import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.text.format.DateFormat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Article
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mcplocal.app.McpLocalApp
import com.mcplocal.app.data.resolvedContextTokens
import com.mcplocal.app.ui.components.Expandable
import com.mcplocal.app.ui.components.GroupDivider
import com.mcplocal.app.ui.components.InlineNotice
import com.mcplocal.app.ui.components.ListRow
import com.mcplocal.app.ui.components.RowGroup
import com.mcplocal.app.ui.components.ScreenHeader
import com.mcplocal.app.ui.components.SectionHeader
import com.mcplocal.app.ui.components.SegmentedChoice
import com.mcplocal.app.ui.components.SwitchRow
import com.mcplocal.app.ui.components.Tone
import com.mcplocal.app.ui.memory.MemoryPage
import com.mcplocal.app.ui.memory.MemoryViewModel
import com.mcplocal.app.ui.soul.PersonalityPage
import com.mcplocal.app.ui.soul.SoulViewModel
import com.mcplocal.app.ui.theme.AppSpacing
import com.mcplocal.app.ui.theme.LocalReducedMotion
import java.util.Calendar

private enum class SettingsPage { Home, Personality, Memory, PhoneAccess, ToolApprovals, Data }

/**
 * Settings hub. A plain grouped list that pushes pages with a back arrow — one level of
 * navigation, no tabs in tabs. Back from a page returns to the list first.
 *
 * Optional hooks (the screen hides the matching row when one is null):
 * [onClearChat] clears the conversation (owned by the chat screen), [onOpenModels] jumps to the
 * Models tab, [onReloadModel] reloads the loaded model so a new conversation length applies now.
 */
@Composable
fun SettingsScreen(
    soulViewModel: SoulViewModel,
    memoryViewModel: MemoryViewModel,
    settingsViewModel: SettingsViewModel,
    modifier: Modifier = Modifier,
    onClearChat: (() -> Unit)? = null,
    onOpenModels: (() -> Unit)? = null,
    onReloadModel: (() -> Unit)? = null,
) {
    var page by rememberSaveable { mutableStateOf(SettingsPage.Home) }
    val reduced = LocalReducedMotion.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl

    BackHandler(enabled = page != SettingsPage.Home) { page = SettingsPage.Home }

    // Cap the reading width so pages stay comfortable in landscape and on tablets.
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        AnimatedContent(
            targetState = page,
            modifier = Modifier.widthIn(max = 720.dp).fillMaxSize(),
            transitionSpec = {
                if (reduced) {
                    fadeIn() togetherWith fadeOut()
                } else {
                    val toPage = targetState != SettingsPage.Home
                    val direction = if (rtl) -1 else 1
                    (fadeIn(tween(180)) + slideInHorizontally(tween(180)) { direction * (if (toPage) it / 10 else -it / 10) })
                        .togetherWith(fadeOut(tween(120)))
                }
            },
            label = "settingsPage",
        ) { current ->
            val back = { page = SettingsPage.Home }
            when (current) {
                SettingsPage.Home -> SettingsHome(
                    soulViewModel = soulViewModel,
                    memoryViewModel = memoryViewModel,
                    settingsViewModel = settingsViewModel,
                    onOpen = { page = it },
                    onOpenModels = onOpenModels,
                    onReloadModel = onReloadModel,
                )
                SettingsPage.Personality -> PersonalityPage(soulViewModel, onBack = back)
                SettingsPage.Memory -> MemoryPage(memoryViewModel, onBack = back)
                SettingsPage.PhoneAccess -> PhoneAccessPage(onBack = back)
                SettingsPage.ToolApprovals -> ToolApprovalsPage(settingsViewModel, onBack = back)
                SettingsPage.Data -> DataPage(
                    settingsViewModel = settingsViewModel,
                    memoryViewModel = memoryViewModel,
                    soulViewModel = soulViewModel,
                    onClearChat = onClearChat,
                    onOpenModels = onOpenModels,
                    onBack = back,
                )
            }
        }
    }
}

@Composable
private fun Chevron() {
    Icon(
        Icons.AutoMirrored.Outlined.KeyboardArrowRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun SettingsHome(
    soulViewModel: SoulViewModel,
    memoryViewModel: MemoryViewModel,
    settingsViewModel: SettingsViewModel,
    onOpen: (SettingsPage) -> Unit,
    onOpenModels: (() -> Unit)?,
    onReloadModel: (() -> Unit)?,
) {
    val context = LocalContext.current
    val soulState by soulViewModel.uiState.collectAsStateWithLifecycle()
    val memories by memoryViewModel.memories.collectAsStateWithLifecycle()
    val state by settingsViewModel.uiState.collectAsStateWithLifecycle()
    val storage by settingsViewModel.storage.collectAsStateWithLifecycle()
    val settings = state.settings
    val access = rememberAccessState()
    var lengthChanged by rememberSaveable { mutableStateOf(false) }
    var showLicences by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) { settingsViewModel.refreshStorage() }

    // Asked here, in context, the moment check-ins are switched on — never at app start.
    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    val contextIndex = contextChoiceIndex(settings.resolvedContextTokens)
    val chosen = CONTEXT_CHOICES[contextIndex]
    val totalRam = remember(context) {
        ActivityManager.MemoryInfo().also { (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it) }.totalMem
    }
    val ramWarning = contextRamWarning(chosen.tokens, totalRam)
    val allowedCount = state.alwaysAllowedTools.size
    // Reading engine state at composition: Settings is re-entered fresh each time the tab is opened.
    val loadedModel = McpLocalApp.instance?.engine?.loadedModelName

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader(title = "Settings")

        SectionHeader("Assistant")
        RowGroup {
            ListRow(
                title = "Personality",
                subtitle = if (soulState.dirty) "${soulState.savedName} · unsaved changes" else soulState.savedName,
                icon = Icons.Outlined.Psychology,
                trailing = { Chevron() },
                onClick = { onOpen(SettingsPage.Personality) },
            )
            GroupDivider()
            ListRow(
                title = "Memory",
                subtitle = when (memories.size) {
                    0 -> "Nothing remembered yet"
                    else -> plural(memories.size, "thing remembered", "things remembered") + " · stays on this phone"
                },
                icon = Icons.Outlined.Memory,
                trailing = { Chevron() },
                onClick = { onOpen(SettingsPage.Memory) },
            )
        }

        SectionHeader("Behaviour")
        RowGroup {
            SwitchRow(
                title = "Web access",
                subtitle = if (settings.webToolsEnabled) {
                    "On. It can search the web and read pages when you ask, and still checks with you first."
                } else {
                    "Off. Everything stays on the phone."
                },
                icon = Icons.Outlined.Language,
                checked = settings.webToolsEnabled,
                onCheckedChange = settingsViewModel::setWebToolsEnabled,
            )
            GroupDivider()
            SwitchRow(
                title = "Background check-ins",
                subtitle = if (settings.heartbeatEnabled) {
                    "On. About every 30 minutes it quietly reviews your memories and connections, and notifies you only if something needs attention."
                } else {
                    "Off. It only does something when you open the app."
                },
                icon = Icons.Outlined.Notifications,
                checked = settings.heartbeatEnabled,
                onCheckedChange = { on ->
                    settingsViewModel.setHeartbeatEnabled(on)
                    if (on && !access.notifications && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    ) {
                        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                },
            )
            Expandable(visible = settings.heartbeatEnabled) {
                Column {
                    ActiveHours(
                        start = settings.quietHoursStart,
                        end = settings.quietHoursEnd,
                        onChange = settingsViewModel::setActiveHours,
                    )
                    if (!access.notifications) {
                        InlineNotice(
                            text = "Notifications are off, so you won't see check-ins.",
                            tone = Tone.Warning,
                            actionLabel = "Fix",
                            onAction = { onOpen(SettingsPage.PhoneAccess) },
                            modifier = Modifier.padding(start = AppSpacing.md, end = AppSpacing.md, bottom = AppSpacing.sm),
                        )
                    }
                    Text(
                        "Uses very little battery. Android may run it a bit late, and it pauses while Battery Saver is on. " +
                            "It never loads a model by itself; if none is loaded it still checks memories and connections.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = AppSpacing.md, end = AppSpacing.md, bottom = AppSpacing.md),
                    )
                }
            }
            GroupDivider()
            Column(Modifier.fillMaxWidth().padding(AppSpacing.md)) {
                Text("Conversation length", style = MaterialTheme.typography.titleMedium)
                Text(
                    "${chosen.label}: it can keep ${chosen.blurb} of chat in mind at once. Longer remembers more " +
                        "but uses more of the phone's memory.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = AppSpacing.xs, bottom = AppSpacing.md),
                )
                SegmentedChoice(
                    options = CONTEXT_CHOICES.map { it.label },
                    selectedIndex = contextIndex,
                    onSelect = {
                        settingsViewModel.setContextTokens(CONTEXT_CHOICES[it].tokens)
                        lengthChanged = true
                    },
                )
                if (ramWarning != null) {
                    InlineNotice(text = ramWarning, tone = Tone.Warning, modifier = Modifier.padding(top = AppSpacing.sm))
                }
                if (lengthChanged) {
                    val canReload = onReloadModel != null && loadedModel != null
                    InlineNotice(
                        text = if (canReload) "Applies the next time the model loads." else "Applies the next time a model loads.",
                        actionLabel = if (canReload) "Reload now" else null,
                        onAction = if (canReload) ({ lengthChanged = false; onReloadModel?.invoke() }) else null,
                        modifier = Modifier.padding(top = AppSpacing.sm),
                    )
                }
            }
        }

        SectionHeader("Privacy and data")
        RowGroup {
            ListRow(
                title = "Phone access",
                subtitle = "${access.grantedCount} of ${access.totalCount} permissions on · you decide each one",
                icon = Icons.Outlined.PhoneAndroid,
                trailing = { Chevron() },
                onClick = { onOpen(SettingsPage.PhoneAccess) },
            )
            GroupDivider()
            ListRow(
                title = "Allowed tools",
                subtitle = when (allowedCount) {
                    0 -> "Every tool asks before it runs"
                    else -> plural(allowedCount, "tool runs", "tools run") + " without asking"
                },
                icon = Icons.Outlined.Shield,
                trailing = { Chevron() },
                onClick = { onOpen(SettingsPage.ToolApprovals) },
            )
            GroupDivider()
            ListRow(
                title = "Your data",
                subtitle = storage?.let { "${formatBytes(it.total)} on this phone · clear or erase" } ?: "Sizes, clear history, erase",
                icon = Icons.Outlined.Storage,
                trailing = { Chevron() },
                onClick = { onOpen(SettingsPage.Data) },
            )
        }

        SectionHeader("About")
        RowGroup {
            ListRow(
                title = "Bivvy ${appVersion()}".trim(),
                subtitle = "Chats and memories stay on this phone. Downloads and web access use the internet.",
                icon = Icons.Outlined.Info,
            )
            GroupDivider()
            ListRow(
                title = "Model in use",
                subtitle = loadedModel ?: if (onOpenModels != null) "None loaded. Tap to choose one." else "None loaded",
                icon = if (loadedModel != null) Icons.Outlined.CheckCircle else Icons.Outlined.Lock,
                trailing = if (onOpenModels != null && loadedModel == null) ({ Chevron() }) else null,
                onClick = if (onOpenModels != null && loadedModel == null) onOpenModels else null,
            )
            GroupDivider()
            ListRow(
                title = "Open-source licences",
                icon = Icons.Outlined.Article,
                trailing = { Chevron() },
                onClick = { showLicences = true },
            )
        }
        Spacer(Modifier.height(AppSpacing.xl))
    }

    if (showLicences) {
        AlertDialog(
            onDismissRequest = { showLicences = false },
            shape = MaterialTheme.shapes.extraLarge,
            title = { Text("Open-source licences") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "Bivvy is open source under the Apache License 2.0. It is built with Jetpack Compose and AndroidX, Kotlin and " +
                            "kotlinx libraries, Ktor, WorkManager, Apache Commons Compress and LiteRT-LM (all Apache License 2.0), " +
                            "and the MCP Kotlin SDK (MIT, and Apache 2.0 for newer code). The text font is Literata " +
                            "(SIL Open Font License 1.1).\n\n" +
                            "Local MCP servers run inside PRoot (GPL-2.0) and talloc (LGPL-3.0), shipped unmodified from the " +
                            "Kai 9000 project, on an Alpine Linux root filesystem downloaded when first needed. PRoot runs as a " +
                            "separate program. You can get the source code from github.com/termux/proot (commit 4dba3afb) and " +
                            "samba.org/ftp/talloc (version 2.4.3); this offer is valid for at least three years from each release. " +
                            "The full texts and exact versions are in THIRD_PARTY_NOTICES.md in the project repository.\n\n" +
                            "AI models you download keep their own licences, so check the model's page on Hugging Face. Gemma 4 models are " +
                            "released under the Apache License 2.0; earlier Gemma models use the Gemma Terms of Use.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showLicences = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Close") } },
        )
    }
}

@Composable
private fun appVersion(): String {
    val context = LocalContext.current
    return remember(context) {
        try {
            val name = context.packageManager.getPackageInfo(context.packageName, 0).versionName
            if (name.isNullOrBlank()) "" else "v$name"
        } catch (_: PackageManager.NameNotFoundException) {
            ""
        }
    }
}

/** Formats an hour of the day the way the phone's clock does (12h or 24h, locale aware). */
@Composable
private fun rememberHourFormatter(): (Int) -> String {
    val context = LocalContext.current
    return remember(context) {
        val format = DateFormat.getTimeFormat(context)
        val cal = Calendar.getInstance()
        val formatter: (Int) -> String = { hour ->
            cal.set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            cal.set(Calendar.MINUTE, 0)
            format.format(cal.time)
        }
        formatter
    }
}

/**
 * The hours the check-ins may run: a "From" and an "Until" time, either of which can be on the
 * far side of midnight (22:00 → 06:00 works). Equal times mean all day. Saved on each pick.
 */
@Composable
private fun ActiveHours(start: Int, end: Int, onChange: (Int, Int) -> Unit) {
    val format = rememberHourFormatter()
    val big = LocalDensity.current.fontScale > 1.3f
    val summary = activeHoursSummary(start, end, format)

    Column(Modifier.fillMaxWidth().padding(start = AppSpacing.md, end = AppSpacing.md, bottom = AppSpacing.sm)) {
        Text("Active hours: $summary", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        val from: @Composable (Modifier) -> Unit = { m ->
            HourPicker("From", start, format, m) { onChange(it, end % 24) }
        }
        val until: @Composable (Modifier) -> Unit = { m ->
            HourPicker("Until", end % 24, format, m) { onChange(start, it) }
        }
        if (big) {
            Column(Modifier.padding(top = AppSpacing.sm), verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                from(Modifier.fillMaxWidth())
                until(Modifier.fillMaxWidth())
            }
        } else {
            Row(Modifier.padding(top = AppSpacing.sm), horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                from(Modifier.weight(1f))
                until(Modifier.weight(1f))
            }
        }
        Text(
            "Outside these hours it stays silent. Pick the same time twice for all day.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = AppSpacing.sm),
        )
    }
}

@Composable
private fun HourPicker(label: String, hour: Int, format: (Int) -> String, modifier: Modifier, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(
            onClick = { open = true },
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).semantics {
                contentDescription = "$label time"
                stateDescription = format(hour)
            },
        ) {
            Text("$label ${format(hour)}", maxLines = 1)
            Icon(Icons.Outlined.ExpandMore, contentDescription = null, modifier = Modifier.padding(start = AppSpacing.xs))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            HOURS.forEach { h ->
                DropdownMenuItem(
                    text = {
                        Text(
                            format(h),
                            color = if (h == hour) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                        )
                    },
                    onClick = {
                        open = false
                        onPick(h)
                    },
                )
            }
        }
    }
}
