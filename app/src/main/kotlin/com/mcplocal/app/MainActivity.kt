package com.mcplocal.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import com.mcplocal.app.ui.components.HeaderRule
import com.mcplocal.app.ui.theme.AppSpacing
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mcplocal.app.actions.Notifications
import com.mcplocal.app.ui.chat.ChatScreen
import com.mcplocal.app.ui.chat.ChatViewModel
import com.mcplocal.app.ui.mcp.McpInteractionHost
import com.mcplocal.app.ui.memory.MemoryViewModel
import com.mcplocal.app.ui.models.ModelsScreen
import com.mcplocal.app.ui.models.ModelsViewModel
import com.mcplocal.app.ui.servers.ServersScreen
import com.mcplocal.app.ui.servers.ServersViewModel
import com.mcplocal.app.ui.settings.SettingsScreen
import com.mcplocal.app.ui.settings.SettingsViewModel
import com.mcplocal.app.ui.soul.SoulViewModel
import com.mcplocal.app.ui.theme.LocalReducedMotion
import com.mcplocal.app.ui.theme.McpLocalTheme

/** Single activity hosting the Compose UI: Chat / Tools / Models / Settings. */
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Notifications.ensureChannel(this)
        // Notification / calendar permissions are requested in context, when the user approves a tool
        // that needs one (see ChatScreen), not in a burst at launch.
        setContent {
            McpLocalTheme {
                MainTabs()
            }
        }
    }
}

/**
 * Four destinations (docs/UX-REDESIGN.md §3). Settings is a plain list that
 * drills into pages, so there are no tabs inside tabs.
 */
internal enum class Tab(val label: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    CHAT("Chat", Icons.AutoMirrored.Outlined.Chat, Icons.AutoMirrored.Filled.Chat),
    TOOLS("Tools", Icons.Outlined.Extension, Icons.Filled.Extension),
    MODELS("Models", Icons.Outlined.Memory, Icons.Filled.Memory),
    SETTINGS("Settings", Icons.Outlined.Settings, Icons.Filled.Settings),
}

@Composable
private fun MainTabs() {
    var selectedTab by rememberSaveable { mutableStateOf(Tab.CHAT) }

    // Chat first: the Models tab hands downloaded models to it for engine loading,
    // then jumps back to the Chat tab so the user sees the load happening.
    val chatViewModel: ChatViewModel = viewModel(factory = ChatViewModel.Factory)
    val modelsViewModel: ModelsViewModel = viewModel(
        key = "models",
        factory = ModelsViewModel.factory(
            onModelReady = { file ->
                selectedTab = Tab.CHAT
                chatViewModel.loadModel(file)
            },
        ),
    )
    val soulViewModel: SoulViewModel = viewModel(factory = SoulViewModel.Factory)
    val memoryViewModel: MemoryViewModel = viewModel(factory = MemoryViewModel.Factory)
    // Created here, not inside the Tools tab, so saved servers auto-connect at app start.
    val serversViewModel: ServersViewModel = viewModel(factory = ServersViewModel.Factory)
    val settingsViewModel: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory)

    // SAF picker kept as a side-load fallback for .litertlm files from anywhere.
    val modelPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(chatViewModel::importModel) }

    // App-scoped, so an MCP server's question or model request shows on whichever tab is open.
    val mcpBroker = remember { McpLocalApp.instance?.mcpInteractionBroker }

    // Predictable back: from any other tab, Back returns to Chat before leaving the app.
    // (Settings registers its own deeper handler for its sub-pages, which takes precedence.)
    BackHandler(enabled = selectedTab != Tab.CHAT) { selectedTab = Tab.CHAT }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(Modifier.fillMaxSize()) {
            AppShell(selectedTab = selectedTab, onSelect = { selectedTab = it }) { tab, contentModifier ->
                when (tab) {
                    Tab.CHAT -> ChatScreen(
                        viewModel = chatViewModel,
                        onImportModel = { modelPicker.launch(arrayOf("*/*")) },
                        onBrowseModels = { selectedTab = Tab.MODELS },
                        modifier = contentModifier,
                    )
                    Tab.TOOLS -> ServersScreen(viewModel = serversViewModel, modifier = contentModifier)
                    Tab.MODELS -> ModelsScreen(
                        viewModel = modelsViewModel,
                        modifier = contentModifier,
                        onImportModel = { modelPicker.launch(arrayOf("*/*")) },
                    )
                    Tab.SETTINGS -> SettingsScreen(
                        soulViewModel = soulViewModel,
                        memoryViewModel = memoryViewModel,
                        settingsViewModel = settingsViewModel,
                        modifier = contentModifier,
                        onClearChat = chatViewModel::newChat,
                        onOpenModels = { selectedTab = Tab.MODELS },
                        // Reloads the current model (e.g. so a new conversation length applies now); no-op without one.
                        onReloadModel = chatViewModel::retryLoad,
                    )
                }
            }
            mcpBroker?.let { McpInteractionHost(broker = it, modifier = Modifier.align(Alignment.TopCenter)) }
        }
    }
}

/**
 * Bottom bar + fading tab content, and the one place that decides how system bars and the
 * keyboard inset the screen.
 *
 * Insets are handled here, exactly once: [Scaffold] pads its content by `safeDrawing`
 * (status bar, cutouts, navigation bar and the keyboard). While the keyboard is up the
 * bottom bar is not shown — it would only sit on top of the keyboard and waste a row of
 * space — so the content's bottom padding becomes the keyboard height and a composer sits
 * directly above the keys. Screens must therefore NOT add their own `imePadding()`.
 */
@Composable
internal fun AppShell(
    selectedTab: Tab,
    onSelect: (Tab) -> Unit,
    content: @Composable (tab: Tab, contentModifier: Modifier) -> Unit,
) {
    val reduced = LocalReducedMotion.current
    val keyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val configuration = LocalConfiguration.current
    // Landscape: a side rail instead of a bottom bar, which would eat a quarter of a short screen.
    val useRail = configuration.screenWidthDp > configuration.screenHeightDp && configuration.screenWidthDp >= 480
    // Each tab keeps its own remembered state (typed draft, scroll position, expanded cards) while another tab is open.
    val stateHolder = rememberSaveableStateHolder()

    // Four labels share one row: cap their scaling at 130% (WCAG 1.4.4 asks for 200% via the system
    // setting elsewhere; labels here ellipsize rather than break) so "Settings" never wraps mid-word.
    @Composable
    fun WithCappedFont(inner: @Composable () -> Unit) {
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = minOf(density.fontScale, 1.3f))) { inner() }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        bottomBar = {
            if (!keyboardOpen && !useRail) {
                WithCappedFont { NotebookTabBar(selectedTab, onSelect) }
            }
        },
    ) { innerPadding ->
        Row(Modifier.padding(innerPadding).consumeWindowInsets(innerPadding).fillMaxSize()) {
            if (useRail) {
                WithCappedFont { NotebookTabRail(selectedTab, onSelect) }
            }
            // Fade-through, not slide: the four tabs are peers, not a sequence.
            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = {
                    if (reduced) {
                        fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                    } else {
                        fadeIn(tween(180, delayMillis = 60)) togetherWith fadeOut(tween(90))
                    }
                },
                label = "tabContent",
                modifier = Modifier.weight(1f).fillMaxSize(),
            ) { tab ->
                stateHolder.SaveableStateProvider(tab.name) { content(tab, Modifier) }
            }
        }
    }
}

private val AppSpacingRailTop = 8.dp


/** One tab label: italic words, the current one in ink with a short orange underline. No icons, no pill. */
@Composable
private fun NotebookTab(tab: Tab, selected: Boolean, onSelect: (Tab) -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .selectable(selected = selected, role = Role.Tab, onClick = { onSelect(tab) })
            .heightIn(min = 56.dp)
            .padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            tab.label,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleSmall.copy(fontStyle = FontStyle.Italic),
            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Box(
            Modifier
                .padding(top = 3.dp)
                .size(width = 24.dp, height = 2.dp)
                .background(if (selected) MaterialTheme.colorScheme.primary else Color.Transparent),
        )
    }
}

@Composable
private fun NotebookTabBar(selectedTab: Tab, onSelect: (Tab) -> Unit) {
    Column(Modifier.background(MaterialTheme.colorScheme.background).navigationBarsPadding()) {
        HeaderRule(Modifier.padding(horizontal = AppSpacing.md))
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            Tab.entries.forEach { tab -> NotebookTab(tab, tab == selectedTab, onSelect, Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun NotebookTabRail(selectedTab: Tab, onSelect: (Tab) -> Unit) {
    Row(Modifier.background(MaterialTheme.colorScheme.background).width(104.dp).fillMaxHeight()) {
        Column(Modifier.weight(1f).padding(top = AppSpacingRailTop).selectableGroup()) {
            Tab.entries.forEach { tab -> NotebookTab(tab, tab == selectedTab, onSelect, Modifier.fillMaxWidth()) }
        }
        Spacer(Modifier.fillMaxHeight().width(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
    }
}
