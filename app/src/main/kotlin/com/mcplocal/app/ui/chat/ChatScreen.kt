package com.mcplocal.app.ui.chat

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.AddComment
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Event
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mcplocal.app.McpLocalApp
import com.mcplocal.app.ui.components.BubbleShape
import com.mcplocal.app.ui.components.HeaderRule
import com.mcplocal.app.ui.components.GroupDivider
import com.mcplocal.app.ui.components.InlineNotice
import com.mcplocal.app.ui.components.ListRow
import com.mcplocal.app.ui.components.PrimaryButton
import com.mcplocal.app.ui.components.QuietButton
import com.mcplocal.app.ui.components.RowGroup
import com.mcplocal.app.ui.components.SecondaryButton
import com.mcplocal.app.ui.components.ThinkingDots
import com.mcplocal.app.ui.components.Tone
import com.mcplocal.app.ui.theme.AppSpacing
import com.mcplocal.app.ui.theme.LocalReducedMotion
import com.mcplocal.app.ui.theme.Springs
import com.mcplocal.app.ui.theme.extras
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

private data class Suggestion(val text: String, val icon: ImageVector)

/** Starter prompts on an empty conversation: one tap sends them. */
private val SUGGESTIONS = listOf(
    Suggestion("What can you do offline?", Icons.Outlined.Info),
    Suggestion("Remember that I prefer short answers", Icons.Outlined.Edit),
    Suggestion("Plan my day in 3 steps", Icons.Outlined.Event),
    Suggestion("Quiz me on world capitals", Icons.Outlined.School),
)

/** Scrolls past any item height: "bottom of this item" for scrollToItem. */
private const val TO_BOTTOM = Int.MAX_VALUE / 2

/** Reading measure on tablets / landscape; the chat column is centred in wider windows. */
private val MaxContentWidth = 720.dp

/**
 * Root chat UI. Always shows the header (which model, is it ready, "on this
 * device"), then one body per [ChatUiState]; every state offers a way forward.
 *
 * Parameters after [modifier] are optional extras (history while no model is ready, edit/undo/retry
 * actions) so existing call sites keep compiling.
 */
@Composable
fun ChatScreen(
    state: ChatUiState,
    onImportModel: () -> Unit,
    onBrowseModels: () -> Unit,
    onSend: (String) -> Unit,
    onNewChat: () -> Unit,
    onStop: () -> Unit,
    onChoiceSelected: (String) -> Unit,
    onApprovalDecision: (ApprovalDecision) -> Unit,
    modifier: Modifier = Modifier,
    modelInfo: ModelInfo = ModelInfo(),
    savedMessages: List<ChatMessage> = emptyList(),
    draftPrefill: Flow<String>? = null,
    onRetryTurn: () -> Unit = {},
    onEditLast: () -> Unit = {},
    onDismissError: () -> Unit = {},
    onDismissNotice: () -> Unit = {},
    onUndoNewChat: () -> Unit = {},
    onRetryLoad: () -> Unit = {},
) {
    val ready = state as? ChatUiState.Ready
    val kind = state.kind()
    val modelName = ready?.modelName ?: modelInfo.name
    val messages = ready?.messages ?: savedMessages
    val context = LocalContext.current

    // Permissions are asked for in context: when the user approves a tool that needs one.
    var deferredDecision by remember { mutableStateOf<ApprovalDecision?>(null) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        // Granted or not, the user's decision stands; the tool reports back if it still can't run.
        deferredDecision?.let(onApprovalDecision)
        deferredDecision = null
    }
    val decide: (ApprovalDecision) -> Unit = { decision ->
        val missing = if (decision == ApprovalDecision.DENY) {
            emptyList()
        } else {
            requiredPermissionsFor(ready?.pendingApproval?.toolName, Build.VERSION.SDK_INT)
                .filter { ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED }
        }
        if (missing.isEmpty()) {
            onApprovalDecision(decision)
        } else {
            deferredDecision = decision
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    // No imePadding here: AppShell insets the whole screen for the keyboard exactly once.
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = MaxContentWidth).fillMaxSize()) {
            // On a short screen the keyboard leaves little room; the header can wait until it closes.
            val keyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
            val shortScreen = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 700
            if (!(keyboardOpen && shortScreen)) ChatHeader(
                state = kind,
                modelName = modelName,
                importing = modelInfo.importing,
                canStartNew = ready != null && ready.messages.isNotEmpty() && !ready.isGenerating,
                onOpenModels = onBrowseModels,
                onNewChat = onNewChat,
                onUndoNewChat = onUndoNewChat,
                hasMessages = messages.isNotEmpty(),
            )
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    kind == StateKind.READY && ready != null -> {
                        KeepScreenOn(active = ready.isGenerating)
                        Conversation(
                            messages = ready.messages,
                            ready = ready,
                            gate = ComposerGate.Open,
                            banner = null,
                            onSend = onSend,
                            onStop = onStop,
                            onChoiceSelected = onChoiceSelected,
                            draftPrefill = draftPrefill,
                            onRetryTurn = onRetryTurn,
                            onEditLast = onEditLast,
                            onDismissError = onDismissError,
                            onDismissNotice = onDismissNotice,
                        )
                        ready.pendingApproval?.let { pending ->
                            ApprovalDialog(pending = pending, onDecision = decide)
                        }
                    }

                    messages.isNotEmpty() -> Conversation(
                        // The chat is still readable while the model loads or if it failed.
                        messages = messages,
                        ready = null,
                        gate = composerGate(
                            when (kind) { StateKind.LOADING -> ChatStateKind.LOADING; StateKind.ERROR -> ChatStateKind.ERROR; else -> ChatStateKind.NO_MODEL },
                            modelName,
                        ),
                        banner = {
                            StatusBanner(kind, state, modelName, modelInfo.importing, onBrowseModels, onRetryLoad)
                        },
                        onSend = onSend,
                        onStop = onStop,
                        onChoiceSelected = onChoiceSelected,
                        draftPrefill = draftPrefill,
                        onRetryTurn = onRetryTurn,
                        onEditLast = onEditLast,
                        onDismissError = onDismissError,
                        onDismissNotice = onDismissNotice,
                    )

                    kind == StateKind.LOADING -> LoadingBody(modelName, modelInfo.importing)

                    kind == StateKind.ERROR -> SetupPrompt(
                        title = "Couldn't load the model",
                        body = (state as? ChatUiState.ModelError)?.message.orEmpty(),
                        primaryLabel = if (modelName != null) "Try again" else "Choose a model",
                        onPrimary = if (modelName != null) onRetryLoad else onBrowseModels,
                        secondaryLabel = if (modelName != null) "Choose another model" else null,
                        onSecondary = onBrowseModels,
                        onImport = onImportModel,
                        error = true,
                    )

                    else -> SetupPrompt(
                        title = "Get a model to start",
                        body = "A model is the AI itself — one file that lives on your phone. " +
                            "Download it once and everything works offline, privately.",
                        primaryLabel = "Get a model",
                        onPrimary = onBrowseModels,
                        onImport = onImportModel,
                    )
                }
            }
        }
    }
}

private enum class StateKind { NO_MODEL, LOADING, ERROR, READY }

private fun ChatUiState.kind(): StateKind = when (this) {
    ChatUiState.NoModel -> StateKind.NO_MODEL
    ChatUiState.ModelLoading -> StateKind.LOADING
    is ChatUiState.ModelError -> StateKind.ERROR
    is ChatUiState.Ready -> StateKind.READY
}

// ─── Header ──────────────────────────────────────────────────────────────────

/**
 * Answers "is it working, and is it private?" at a glance. The left block is
 * one big tap target that opens the Models tab; the right is New chat.
 */
@Composable
private fun ChatHeader(
    state: StateKind,
    modelName: String?,
    importing: Boolean,
    canStartNew: Boolean,
    hasMessages: Boolean,
    onOpenModels: () -> Unit,
    onNewChat: () -> Unit,
    onUndoNewChat: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val (statusText, tone) = when (state) {
        StateKind.NO_MODEL -> "No model yet" to Tone.Warning
        StateKind.LOADING -> (if (importing) "Copying model…" else "Loading model…") to Tone.Warning
        StateKind.ERROR -> "Couldn't load" to Tone.Negative
        StateKind.READY -> "On this device" to Tone.Positive
    }
    val statusColor = when (tone) {
        Tone.Positive -> MaterialTheme.extras.successText
        Tone.Warning -> MaterialTheme.extras.warningText
        Tone.Negative -> MaterialTheme.extras.errorText
        Tone.Neutral -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val title = modelName ?: "Bivvy"
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    // The chat is cleared in one tap, so the tap that clears it also offers the way back.
    LaunchedEffect(hasMessages) { if (hasMessages) snackbar.currentSnackbarData?.dismiss() }

    Row(
        Modifier.fillMaxWidth().padding(start = AppSpacing.xs, end = AppSpacing.xs, top = AppSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .heightIn(min = 56.dp)
                .clip(MaterialTheme.shapes.medium)
                .clickable(role = Role.Button, onClickLabel = "Change model", onClick = onOpenModels)
                .padding(horizontal = AppSpacing.sm + AppSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f, fill = false)) {
                Text(
                    title,
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    statusText.lowercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = statusColor,
                )
            }
            Icon(
                Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = AppSpacing.xs).size(20.dp),
            )
        }
        AnimatedVisibility(visible = canStartNew, enter = fadeIn(), exit = fadeOut()) {
            IconButton(
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                    onNewChat()
                    scope.launch {
                        val result = snackbar.showSnackbar(
                            message = "Chat cleared",
                            actionLabel = "Undo",
                            duration = SnackbarDuration.Long,
                        )
                        if (result == SnackbarResult.ActionPerformed) onUndoNewChat()
                    }
                },
                modifier = Modifier.size(48.dp),
            ) { Icon(Icons.Outlined.AddComment, contentDescription = "New chat") }
        }
    }
    HeaderRule(Modifier.padding(horizontal = AppSpacing.md + AppSpacing.xs))
    SnackbarHost(snackbar, Modifier.padding(horizontal = AppSpacing.sm))
}

// ─── First run / loading / error ─────────────────────────────────────────────

/** Fills the space, centres its content, and scrolls when the content doesn't fit (big text, landscape). */
@Composable
private fun CenteredScrollBody(content: @Composable (roomy: Boolean) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val available = maxHeight
        val roomy = available >= 440.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .heightIn(min = available)
                .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.md),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) { content(roomy) }
    }
}

@Composable
private fun SetupPrompt(
    title: String,
    body: String,
    primaryLabel: String,
    onPrimary: () -> Unit,
    onImport: () -> Unit,
    secondaryLabel: String? = null,
    onSecondary: () -> Unit = {},
    error: Boolean = false,
) {
    CenteredScrollBody { roomy ->
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = if (roomy) AppSpacing.lg else 0.dp).semantics { heading() },
        )
        if (error) {
            InlineNotice(body, tone = Tone.Negative, modifier = Modifier.padding(top = AppSpacing.md))
        } else {
            Text(
                body,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = AppSpacing.sm),
            )
        }
        PrimaryButton(
            primaryLabel,
            onPrimary,
            icon = if (error) Icons.Outlined.Refresh else Icons.Outlined.Download,
            modifier = Modifier.fillMaxWidth().padding(top = AppSpacing.xl),
        )
        if (secondaryLabel != null) {
            SecondaryButton(secondaryLabel, onSecondary, modifier = Modifier.fillMaxWidth().padding(top = AppSpacing.sm))
        }
        // Side-loading is for people who already have a file: present, but not competing with the one obvious path.
        QuietButton("I already have a model file", onImport, modifier = Modifier.fillMaxWidth().padding(top = AppSpacing.sm))
    }
}

@Composable
private fun LoadingBody(modelName: String?, importing: Boolean) {
    CenteredScrollBody { _ ->
        CircularProgressIndicator(Modifier.size(32.dp), strokeWidth = 3.dp)
        Text(
            if (importing) "Copying the model onto your phone…" else "Loading ${modelName ?: "the model"} on this phone…",
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .padding(top = AppSpacing.md)
                .semantics { liveRegion = LiveRegionMode.Polite },
        )
        Text(
            if (importing) "Big files take a minute. Nothing leaves your phone."
            else "This takes 10–20 seconds, longer for big models. Nothing leaves your phone.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = AppSpacing.xs),
        )
    }
}

/** Shown above a disabled composer when there is history but no usable model right now. */
@Composable
private fun StatusBanner(
    kind: StateKind,
    state: ChatUiState,
    modelName: String?,
    importing: Boolean,
    onBrowseModels: () -> Unit,
    onRetryLoad: () -> Unit,
) {
    val modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = AppSpacing.xs)
    when (kind) {
        StateKind.LOADING -> InlineNotice(
            if (importing) "Copying the model onto your phone…" else "Loading ${modelName ?: "the model"} on this phone…",
            modifier = modifier,
        )
        StateKind.ERROR -> InlineNotice(
            (state as? ChatUiState.ModelError)?.message.orEmpty(),
            tone = Tone.Negative,
            actionLabel = if (modelName != null) "Try again" else "Get a model",
            onAction = if (modelName != null) onRetryLoad else onBrowseModels,
            modifier = modifier,
        )
        else -> InlineNotice(
            "No model on this phone. Your earlier chat is still here.",
            tone = Tone.Warning,
            actionLabel = "Get a model",
            onAction = onBrowseModels,
            modifier = modifier,
        )
    }
}

// ─── Conversation ────────────────────────────────────────────────────────────

@Composable
private fun Conversation(
    messages: List<ChatMessage>,
    ready: ChatUiState.Ready?,
    gate: ComposerGate,
    banner: (@Composable () -> Unit)?,
    onSend: (String) -> Unit,
    onStop: () -> Unit,
    onChoiceSelected: (String) -> Unit,
    draftPrefill: Flow<String>?,
    onRetryTurn: () -> Unit,
    onEditLast: () -> Unit,
    onDismissError: () -> Unit,
    onDismissNotice: () -> Unit,
) {
    var draft by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val view = LocalView.current

    val isGenerating = ready?.isGenerating == true
    val recovering = ready?.recovering == true
    val pending = ready?.pendingModelReply.orEmpty()
    val thinking = isGenerating && pending.isBlank()
    val trailingItems = if (pending.isNotEmpty() || thinking) 1 else 0
    val lastIndex = messages.size + trailingItems - 1

    // Messages already in history when the screen opened appear in place; only
    // messages added after that animate in.
    val initialCount = remember { messages.size }

    // Edit: the ViewModel hands the old text back to the composer.
    if (draftPrefill != null) {
        LaunchedEffect(draftPrefill) { draftPrefill.collect { draft = it } }
    }

    // ── Auto-scroll: follow the bottom, but never fight a user who scrolled up to read. ──
    var follow by rememberSaveable { mutableStateOf(true) }
    var didInitialScroll by rememberSaveable { mutableStateOf(false) }
    val unfollowOnUserScrollUp = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f) follow = false
                return Offset.Zero
            }
        }
    }
    val canScrollForward by remember { derivedStateOf { listState.canScrollForward } }
    LaunchedEffect(canScrollForward) { if (!canScrollForward) follow = true } // reached the end: follow again
    // First show: land on the newest message instantly (no scroll-from-the-top animation).
    LaunchedEffect(Unit) {
        if (!didInitialScroll && lastIndex >= 0) listState.scrollToItem(lastIndex, TO_BOTTOM)
        didInitialScroll = true
    }
    LaunchedEffect(messages.size, trailingItems) {
        if (didInitialScroll && follow && lastIndex >= 0) listState.scrollToItem(lastIndex, TO_BOTTOM)
    }
    // While a reply grows, keep its end in view — exactly as far as it overflows, no more.
    LaunchedEffect(follow) {
        if (!follow) return@LaunchedEffect
        snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()
            if (last != null && last.index == info.totalItemsCount - 1) {
                (last.offset + last.size) - (info.viewportEndOffset - info.afterContentPadding)
            } else {
                0
            }
        }.collect { overflow -> if (overflow > 0) listState.scrollBy(overflow.toFloat()) }
    }
    val showJumpButton = canScrollForward && !follow

    // One polite announcement when a reply finishes (never the streaming text itself).
    var wasGenerating by remember { mutableStateOf(false) }
    LaunchedEffect(isGenerating) {
        if (wasGenerating && !isGenerating && ready?.turnError == null) view.announceForAccessibility("Reply complete")
        wasGenerating = isGenerating
    }

    // A tap on a blocked/disabled Send explains itself instead of silently doing nothing.
    var hint by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(hint) {
        if (hint != null) {
            delay(3500)
            hint = null
        }
    }

    val lastUserIndex = messages.indexOfLast { it.role == ChatMessage.Role.USER && it.content is ChatContent.Text }
    val lastModelTextIndex = messages.indexOfLast { it.role == ChatMessage.Role.MODEL && it.content is ChatContent.Text }
    val idle = ready != null && !isGenerating && !recovering
    val unanswered = idle && messages.lastOrNull()?.role == ChatMessage.Role.USER && ready?.turnError == null

    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            if (messages.isEmpty() && !isGenerating) {
                Greeting(onSuggestion = { onSend(it) }, enabled = gate == ComposerGate.Open)
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().nestedScroll(unfollowOnUserScrollUp),
                    contentPadding = PaddingValues(horizontal = AppSpacing.md, vertical = AppSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
                ) {
                    itemsIndexed(messages, key = { _, message -> message.id }) { index, message ->
                        MessageItem(
                            message = message,
                            // A model's text reply replaces the streaming item in place, so it must not
                            // "arrive" a second time; user messages and screens do animate in.
                            animateIn = index >= initialCount &&
                                !(message.role == ChatMessage.Role.MODEL && message.content is ChatContent.Text),
                            showReplyActions = idle && index == lastModelTextIndex && index == messages.lastIndex,
                            showEdit = idle && index == lastUserIndex,
                            onRegenerate = onRetryTurn,
                            onEdit = onEditLast,
                            onChoiceSelected = onChoiceSelected,
                        )
                    }
                    if (pending.isNotEmpty()) {
                        item(key = "streaming") { StreamingReply(pending, streaming = isGenerating) }
                    } else if (thinking) {
                        item(key = "thinking") {
                            ThinkingRow(
                                label = when {
                                    recovering -> "Resetting…"
                                    ready?.activity != null -> ready.activity
                                    else -> "Thinking…"
                                },
                            )
                        }
                    }
                }
            }

            JumpToLatestButton(
                visible = showJumpButton,
                onClick = {
                    follow = true
                    scope.launch { if (lastIndex >= 0) listState.scrollToItem(lastIndex, TO_BOTTOM) }
                },
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = AppSpacing.sm),
            )
        }

        banner?.invoke()

        ready?.turnError?.let { error ->
            InlineNotice(
                error,
                tone = Tone.Negative,
                actionLabel = if (messages.any { it.role == ChatMessage.Role.USER }) "Try again" else null,
                onAction = onRetryTurn,
                onDismiss = onDismissError,
                modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = AppSpacing.xs),
            )
        }
        ready?.notice?.let { notice ->
            InlineNotice(
                notice,
                tone = Tone.Warning,
                onDismiss = onDismissNotice,
                modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = AppSpacing.xs),
            )
        }
        if (unanswered) {
            InlineNotice(
                "That message didn't get an answer.",
                tone = Tone.Warning,
                actionLabel = "Try again",
                onAction = onRetryTurn,
                modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = AppSpacing.xs),
            )
        }
        hint?.let { text ->
            Text(
                text,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .padding(horizontal = AppSpacing.lg, vertical = AppSpacing.xs)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }

        Composer(
            draft = draft,
            onDraftChange = { draft = it },
            isGenerating = isGenerating,
            recovering = recovering,
            gate = gate,
            onSend = {
                when {
                    draft.isBlank() -> Unit
                    gate is ComposerGate.Blocked -> hint = gate.hint
                    isGenerating -> hint = "Wait for the answer to finish, or tap Stop."
                    else -> {
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        follow = true
                        onSend(draft)
                        draft = ""
                    }
                }
            },
            onStop = {
                haptics.performHapticFeedback(HapticFeedbackType.Reject)
                onStop()
            },
        )
    }
}

@Composable
private fun Greeting(onSuggestion: (String) -> Unit, enabled: Boolean) {
    // Scrolls, and drops the suggestion list when space is tight (keyboard open, landscape,
    // small phone, big text) instead of squashing everything into an overlapping strip.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val available = maxHeight // captured: the scope's receiver is not reachable from inside Column
        val fontScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
        val roomy = available >= 520.dp * fontScale
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(min = available)
                .verticalScroll(rememberScrollState())
                .padding(vertical = AppSpacing.md),
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                "What can I help with?",
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.lg),
            )
            Text(
                "Private. Runs on this phone.",
                style = MaterialTheme.typography.bodyMedium.copy(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.fillMaxWidth().padding(start = AppSpacing.lg, end = AppSpacing.lg, top = AppSpacing.xs),
            )
            if (roomy) {
                RowGroup(Modifier.padding(top = AppSpacing.xl)) {
                    SUGGESTIONS.forEachIndexed { index, suggestion ->
                        if (index > 0) GroupDivider()
                        ListRow(
                            title = suggestion.text,
                            onClick = { onSuggestion(suggestion.text) },
                            enabled = enabled,
                            modifier = Modifier.heightIn(min = 56.dp),
                        )
                    }
                }
            }
        }
    }
}

/** A message fading in with a short rise. History loaded at open doesn't animate. */
@Composable
private fun MessageItem(
    message: ChatMessage,
    animateIn: Boolean,
    showReplyActions: Boolean,
    showEdit: Boolean,
    onRegenerate: () -> Unit,
    onEdit: () -> Unit,
    onChoiceSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isUser = message.role == ChatMessage.Role.USER
    val reduced = LocalReducedMotion.current
    val progress = remember { Animatable(if (animateIn && !reduced) 0f else 1f) }
    LaunchedEffect(Unit) { if (progress.value < 1f) progress.animateTo(1f, Springs.spatial()) }

    Box(
        modifier.fillMaxWidth().graphicsLayer {
            alpha = progress.value.coerceIn(0f, 1f)
            translationY = (1f - progress.value) * 12.dp.toPx()
        },
    ) {
        when (val content = message.content) {
            is ChatContent.Text -> if (isUser) {
                UserBubble(content.text, showEdit = showEdit, onEdit = onEdit)
            } else {
                Column {
                    AssistantText(content.text, streaming = false)
                    if (showReplyActions) ReplyActions(content.text, onRegenerate)
                }
            }
            is ChatContent.ScreenContent -> ScreenRenderer(content.screen, onChoiceSelected)
        }
    }
}

@Composable
private fun UserBubble(text: String, showEdit: Boolean, onEdit: () -> Unit) {
    val copy = rememberCopyAction(text)
    val rule = MaterialTheme.colorScheme.primary
    Column(Modifier.fillMaxWidth()) {
        // What you wrote: italic, with a short orange line in the margin, like a pencilled note.
        Box(
            Modifier
                .widthIn(max = 680.dp)
                .drawBehind { drawLine(rule, Offset(1.dp.toPx(), 2.dp.toPx()), Offset(1.dp.toPx(), size.height - 2.dp.toPx()), strokeWidth = 2.dp.toPx()) }
                .pointerInput(text) { detectTapGestures(onLongPress = { copy() }) }
                .semantics { customActions = listOf(CustomAccessibilityAction("Copy message") { copy(); true }) }
                .padding(start = AppSpacing.md, top = AppSpacing.xs, bottom = AppSpacing.xs),
        ) {
            Text(
                text,
                style = MaterialTheme.typography.bodyLarge.copy(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (showEdit) {
            IconButton(onClick = onEdit, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Outlined.Edit, contentDescription = "Edit message", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
            }
        }
    }
}

/** Copy / Share / Try again under the newest answer. */
@Composable
private fun ReplyActions(text: String, onRegenerate: () -> Unit) {
    val copy = rememberCopyAction(text)
    val context = LocalContext.current
    Row(Modifier.padding(top = AppSpacing.xs)) {
        ActionIcon(Icons.Outlined.ContentCopy, "Copy answer", copy)
        ActionIcon(Icons.Outlined.Share, "Share answer") { shareText(context, text) }
        ActionIcon(Icons.Outlined.Refresh, "Try a different answer", onRegenerate)
    }
}

@Composable
private fun ActionIcon(icon: ImageVector, description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(48.dp)) {
        Icon(icon, contentDescription = description, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
    }
}

private fun shareText(context: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    runCatching { context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/**
 * The assistant's reply: no bubble, full width, comfortable reading measure.
 * Finished replies are selectable (system "Copy" on long-press); the one still
 * streaming is not, because selection handles fight with text that is changing.
 */
@Composable
private fun AssistantText(text: String, streaming: Boolean) {
    val copy = rememberCopyAction(text)
    val content = @Composable {
        Column(Modifier.fillMaxWidth()) {
            MarkdownText(text, modifier = Modifier.widthIn(max = 680.dp))
            if (streaming) StreamingDot()
        }
    }
    Box(Modifier.semantics { if (!streaming) customActions = listOf(CustomAccessibilityAction("Copy answer") { copy(); true }) }) {
        if (streaming) content() else SelectionContainer { content() }
    }
}

/**
 * The reply as it streams. Tokens arrive in uneven bursts; showing them raw
 * makes text jump. Instead the visible text chases the received text at a
 * steady pace that speeds up when far behind, advancing in whole words and
 * at most ~30 times a second. Under reduced motion it shows the received text directly.
 */
@Composable
private fun StreamingReply(received: String, streaming: Boolean) {
    val reduced = LocalReducedMotion.current
    var shown by remember { mutableIntStateOf(0) }
    val latest by rememberUpdatedState(received)
    LaunchedEffect(reduced) {
        if (reduced) return@LaunchedEffect
        var lastTick = 0L
        while (true) {
            val now = withFrameNanos { it }
            if (now - lastTick < 32_000_000L) continue
            lastTick = now
            val target = latest.length
            if (shown > target) shown = target
            val backlog = target - shown
            if (backlog > 0) shown += (backlog / 6).coerceIn(2, 60)
        }
    }
    val visible = if (reduced) received else received.take(revealEnd(received, shown.coerceAtMost(received.length)))
    AssistantText(text = visible, streaming = streaming)
}

/** A single pulsing dot under the text that is still arriving; sits where the next word will land. */
@Composable
private fun StreamingDot() {
    val reduced = LocalReducedMotion.current
    val alpha = if (reduced) {
        1f
    } else {
        val transition = rememberInfiniteTransition(label = "streamDot")
        transition.animateFloat(0.3f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "streamDotAlpha").value
    }
    // A pen-nib caret rather than a dot.
    Box(
        Modifier
            .padding(top = AppSpacing.sm)
            .size(width = 2.dp, height = 18.dp)
            .graphicsLayer { this.alpha = alpha }
            .background(MaterialTheme.colorScheme.primary),
    )
}

@Composable
private fun ThinkingRow(label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        // One spoken phrase, not "Thinking" from the dots and "Thinking" from the text.
        modifier = Modifier.clearAndSetSemantics {
            contentDescription = label
            liveRegion = LiveRegionMode.Polite
        },
    ) {
        ThinkingDots()
        Text(
            label,
            modifier = Modifier.padding(start = AppSpacing.sm),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun JumpToLatestButton(visible: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    AnimatedVisibility(visible = visible, modifier = modifier, enter = fadeIn(), exit = fadeOut()) {
        Surface(
            onClick = onClick,
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.size(48.dp).semantics { role = Role.Button },
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.ArrowDownward, contentDescription = "Jump to latest message", modifier = Modifier.size(22.dp))
            }
        }
    }
}

// ─── Composer ────────────────────────────────────────────────────────────────

/**
 * The input: a rounded field with one round action button (Send / working / Stop).
 * The text field stays enabled while an answer is being written (the keyboard must not drop
 * on every send); only sending is held back, and tapping Send when it can't says why.
 */
@Composable
private fun Composer(
    draft: String,
    onDraftChange: (String) -> Unit,
    isGenerating: Boolean,
    recovering: Boolean,
    gate: ComposerGate,
    onSend: () -> Unit,
    onStop: () -> Unit,
) {
    // The Stop affordance only appears after a short guard, so double-taps on Send can't hit it.
    var stopArmed by remember { mutableStateOf(false) }
    LaunchedEffect(isGenerating) {
        stopArmed = false
        if (isGenerating) {
            delay(STOP_GUARD_MS)
            stopArmed = true
        }
    }
    val canSend = draft.isNotBlank() && !isGenerating && gate == ComposerGate.Open
    val mode = actionButtonMode(isGenerating = isGenerating, stopArmed = stopArmed, canSend = canSend)
    var focused by remember { mutableStateOf(false) }
    val placeholder = when {
        recovering -> "Resetting…"
        isGenerating -> "Answering… you can type your next message"
        gate is ComposerGate.Blocked -> gate.placeholder
        else -> "Write a message…"
    }

    // Not a box: one ruled line to write on. It turns orange and thicker while you are typing.
    val lineColor = if (focused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    val lineWidth = if (focused) 2.dp else 1.dp
    Surface(
        modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.md + AppSpacing.xs, vertical = AppSpacing.sm),
        color = Color.Transparent,
    ) {
        Row(
            Modifier
                .drawBehind {
                    val w = lineWidth.toPx()
                    drawLine(lineColor, Offset(0f, size.height - w / 2), Offset(size.width, size.height - w / 2), strokeWidth = w)
                }
                .padding(start = 2.dp, end = 0.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Box(Modifier.weight(1f).heightIn(min = 48.dp).padding(vertical = 12.dp), contentAlignment = Alignment.CenterStart) {
                if (draft.isEmpty()) {
                    Text(
                        placeholder,
                        style = MaterialTheme.typography.bodyLarge.copy(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.clearAndSetSemantics { },
                    )
                }
                BasicTextField(
                    value = draft,
                    onValueChange = onDraftChange,
                    maxLines = 5,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { onSend() }),
                    textStyle = MaterialTheme.typography.bodyLarge.merge(TextStyle(color = MaterialTheme.colorScheme.onSurface)),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { focused = it.isFocused }
                        .semantics { contentDescription = "Message" },
                )
            }
            ActionButton(mode = mode, recovering = recovering, hasDraft = draft.isNotBlank(), onSend = onSend, onStop = onStop)
        }
    }
}

@Composable
private fun ActionButton(mode: ActionButtonMode, recovering: Boolean, hasDraft: Boolean, onSend: () -> Unit, onStop: () -> Unit) {
    val content = when (mode) {
        ActionButtonMode.STOP -> MaterialTheme.colorScheme.onSurface
        ActionButtonMode.SEND -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
    }
    val description = when (mode) {
        ActionButtonMode.STOP -> "Stop generating"
        ActionButtonMode.WORKING -> if (recovering) "Resetting, please wait" else "Answering, please wait"
        else -> "Send"
    }
    Surface(
        onClick = { if (mode == ActionButtonMode.STOP) onStop() else onSend() },
        // A muted Send with text in the box stays tappable: it explains why it can't send.
        enabled = mode == ActionButtonMode.STOP || mode == ActionButtonMode.SEND ||
            (mode == ActionButtonMode.SEND_DISABLED && hasDraft),
        shape = MaterialTheme.shapes.small,
        color = Color.Transparent,
        contentColor = content,
        modifier = Modifier
            .size(width = 64.dp, height = 48.dp)
            .semantics {
                role = Role.Button
                contentDescription = description
                // Announces the Send → working → Stop swap.
                liveRegion = LiveRegionMode.Polite
                if (mode == ActionButtonMode.WORKING) stateDescription = "Busy"
            },
    ) {
        Box(contentAlignment = Alignment.Center) {
            when (mode) {
                ActionButtonMode.STOP -> Text("stop", style = MaterialTheme.typography.titleMedium.copy(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic))
                ActionButtonMode.WORKING -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = content)
                else -> Text("send", style = MaterialTheme.typography.titleMedium.copy(fontStyle = androidx.compose.ui.text.font.FontStyle.Italic))
            }
        }
    }
}

/** Long-press copy: puts [text] on the clipboard with a haptic tick. */
@Composable
internal fun rememberCopyAction(text: String): () -> Unit {
    val clipboard = LocalClipboard.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    return remember(text) {
        {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            scope.launch { clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("message", text))) }
        }
    }
}

/** Convenience collector so MainActivity stays a one-liner. */
@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    onImportModel: () -> Unit,
    onBrowseModels: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val modelInfo by viewModel.modelInfo.collectAsStateWithLifecycle()
    val saved by viewModel.messages.collectAsStateWithLifecycle()
    ChatScreen(
        state = state,
        onImportModel = onImportModel,
        onBrowseModels = onBrowseModels,
        onSend = viewModel::send,
        onNewChat = viewModel::newChat,
        onStop = viewModel::stopGeneration,
        onChoiceSelected = viewModel::sendUserAction,
        onApprovalDecision = viewModel::resolveApproval,
        modifier = modifier,
        modelInfo = modelInfo,
        savedMessages = saved,
        draftPrefill = viewModel.prefillDraft,
        onRetryTurn = viewModel::retryLastTurn,
        onEditLast = viewModel::editLastMessage,
        onDismissError = viewModel::dismissError,
        onDismissNotice = viewModel::dismissNotice,
        onUndoNewChat = viewModel::undoNewChat,
        onRetryLoad = viewModel::retryLoad,
    )
}

/** Keeps the screen awake while the model is generating so streams never stall mid-lock. */
@Composable
private fun KeepScreenOn(active: Boolean) {
    val window = LocalActivity.current?.window ?: return
    if (active) {
        DisposableEffect(Unit) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        }
    }
}
