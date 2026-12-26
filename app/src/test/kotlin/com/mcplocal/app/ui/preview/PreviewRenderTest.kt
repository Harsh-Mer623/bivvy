package com.mcplocal.app.ui.preview

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.mcplocal.app.AppShell
import com.mcplocal.app.Tab
import com.mcplocal.app.ui.chat.ChatMessage
import com.mcplocal.app.ui.chat.ChatScreen
import com.mcplocal.app.ui.chat.ChatUiState
import com.mcplocal.app.ui.components.GroupDivider
import com.mcplocal.app.ui.components.InlineNotice
import com.mcplocal.app.ui.components.ListRow
import com.mcplocal.app.ui.components.PrimaryButton
import com.mcplocal.app.ui.components.RowGroup
import com.mcplocal.app.ui.components.ScreenHeader
import com.mcplocal.app.ui.components.SecondaryButton
import com.mcplocal.app.ui.components.SectionHeader
import com.mcplocal.app.ui.components.SegmentedChoice
import com.mcplocal.app.ui.components.StatusPill
import com.mcplocal.app.ui.components.SwitchRow
import com.mcplocal.app.ui.components.Tone
import com.mcplocal.app.ui.theme.McpLocalTheme
import com.mcplocal.app.data.AppSettings
import com.mcplocal.app.data.HuggingFaceRepository
import com.mcplocal.app.data.Memory
import com.mcplocal.app.data.MemoryRepository
import com.mcplocal.app.data.SettingsStore
import com.mcplocal.app.data.SoulStore
import com.mcplocal.app.data.TokenStore
import com.mcplocal.app.data.ToolApprovalStore
import com.mcplocal.app.mcp.McpManager
import com.mcplocal.app.mcp.McpServer
import com.mcplocal.app.mcp.McpServerState
import com.mcplocal.app.mcp.McpServerStore
import com.mcplocal.app.ui.memory.MemoryPage
import com.mcplocal.app.ui.memory.MemoryViewModel
import com.mcplocal.app.ui.models.ModelsScreen
import com.mcplocal.app.ui.models.ModelsViewModel
import com.mcplocal.app.ui.servers.ServersScreen
import com.mcplocal.app.ui.servers.ServersViewModel
import com.mcplocal.app.ui.settings.SettingsScreen
import com.mcplocal.app.ui.settings.SettingsViewModel
import com.mcplocal.app.ui.soul.PersonalityPage
import com.mcplocal.app.ui.soul.SoulViewModel
import java.io.RandomAccessFile
import java.nio.file.Files
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import java.io.File
import java.io.FileOutputStream
import org.junit.Assume
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders screens to PNG under app/build/previews so the design can be reviewed
 * without a device. Not an assertion test: it only fails if rendering crashes.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
class PreviewRenderTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    /** Opt-in (set RENDER_PREVIEWS=1): Robolectric's bytecode reader trips on JDK 25 class files at teardown, so it must not run in the normal suite. */
    @Before fun onlyWhenAsked() = Assume.assumeTrue(System.getenv("RENDER_PREVIEWS") == "1")

    private fun shot(name: String, dark: Boolean, content: @Composable () -> Unit) = shotInsets(name, dark, -1, content)

    /** [imeDp] < 0: no system insets at all; 0: system bars only; > 0: system bars plus a keyboard of that height. */
    private fun shotInsets(name: String, dark: Boolean, imeDp: Int, content: @Composable () -> Unit, stress: Boolean = false) {
        rule.mainClock.autoAdvance = false // must precede setContent, which otherwise waits for idle
        // Android qualifier order: size before night mode.
        RuntimeEnvironment.setQualifiers("+" + (if (stress) "w320dp-h640dp-" else "w411dp-h891dp-") + (if (dark) "night" else "notnight"))
        RuntimeEnvironment.setFontScale(if (stress) 1.6f else 1f)
        // The app calls enableEdgeToEdge(); without it the decor view swallows the keyboard inset.
        rule.runOnUiThread { androidx.core.view.WindowCompat.setDecorFitsSystemWindows(rule.activity.window, false) }
        rule.setContent {
            McpLocalTheme {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
            }
        }
        // Streaming text and the caret animate forever, so the clock is stepped by hand instead of waiting for idle.
        rule.mainClock.advanceTimeBy(500)
        if (imeDp >= 0) dispatchInsets(imeDp)
        rule.mainClock.advanceTimeBy(1500)
        // captureToImage() needs a real window; drawing the decor view into a bitmap works headlessly.
        val metrics = rule.activity.resources.displayMetrics
        val w = metrics.widthPixels
        val h = metrics.heightPixels
        val view = rule.activity.window.decorView
        view.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, w, h)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val dir = File("build/previews").apply { mkdirs() }
        FileOutputStream(File(dir, "$name-${if (dark) "dark" else "light"}.png")).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** Simulates system bars and (optionally) an open keyboard, the way a real window reports them. */
    private fun dispatchInsets(imeDp: Int) {
        val density = rule.activity.resources.displayMetrics.density
        fun px(dp: Int) = (dp * density).toInt()
        rule.runOnUiThread {
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, px(36), 0, 0))
                .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px(24)))
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, px(imeDp)))
                .setVisible(WindowInsetsCompat.Type.ime(), imeDp > 0)
                .build()
            ViewCompat.dispatchApplyWindowInsets(rule.activity.window.decorView, insets)
        }
    }

    private fun shell(state: ChatUiState) = @Composable {
        AppShell(Tab.CHAT, {}) { _, m -> ChatScreen(state, {}, {}, {}, {}, {}, {}, {}, m) }
    }

    private fun chat(state: ChatUiState) = @Composable {
        ChatScreen(state, {}, {}, {}, {}, {}, {}, {}, Modifier.padding(top = 36.dp))
    }

    private val convo = ChatUiState.Ready(
        messages = listOf(
            ChatMessage.text(ChatMessage.Role.USER, "Plan my day in 3 steps"),
            ChatMessage.text(
                ChatMessage.Role.MODEL,
                "Here's a simple plan:\n\n1. **Morning:** deep work on your most important task.\n2. **Afternoon:** meetings and email, in one block.\n3. **Evening:** walk, dinner, and a short review.\n\nWant me to set a reminder with `set_alarm` for each?",
            ),
            ChatMessage.text(ChatMessage.Role.USER, "Yes, remind me at 9am"),
        ),
        isGenerating = true,
        pendingModelReply = "Done — I've set an alarm for 9:00 AM. I'll keep the rest of the day light so",
    )

    @Test fun chatEmptyDark() = shot("chat-empty", true, chat(ChatUiState.Ready()))
    @Test fun chatEmptyLight() = shot("chat-empty", false, chat(ChatUiState.Ready()))
    @Test fun chatConvoDark() = shot("chat-convo", true, chat(convo))
    @Test fun chatConvoLight() = shot("chat-convo", false, chat(convo))
    @Test fun chatNoModelDark() = shot("chat-nomodel", true, chat(ChatUiState.NoModel))
    @Test fun chatNoModelLight() = shot("chat-nomodel", false, chat(ChatUiState.NoModel))

    @Composable
    private fun Gallery() {
        Column(Modifier.fillMaxSize().padding(top = 36.dp).verticalScroll(rememberScrollState())) {
            ScreenHeader("Settings", subtitle = "Tune how your assistant behaves.")
            SectionHeader("Assistant")
            RowGroup {
                ListRow("Personality", subtitle = "Friendly", icon = Icons.Outlined.Person, onClick = {})
                GroupDivider()
                ListRow("Memory", subtitle = "12 things remembered", icon = Icons.Outlined.Memory, onClick = {}, trailing = { StatusPill("In use", tone = Tone.Positive) })
            }
            SectionHeader("Behaviour")
            RowGroup {
                SwitchRow("Web access", checked = true, onCheckedChange = {}, subtitle = "Lets the assistant search the web")
                GroupDivider()
                SwitchRow("Background check-ins", checked = false, onCheckedChange = {})
            }
            Box(Modifier.padding(16.dp)) { SegmentedChoice(listOf("Short", "Medium", "Long"), 1, {}) }
            Column(Modifier.padding(horizontal = 16.dp)) {
                InlineNotice("Couldn't reach the server.", tone = Tone.Negative, actionLabel = "Retry", onAction = {})
                PrimaryButton("Get a model", {}, modifier = Modifier.padding(top = 12.dp).fillMaxWidth())
                SecondaryButton("Import a file", {})
            }
        }
    }

    @Test fun galleryDark() = shot("gallery", true) { Gallery() }
    @Test fun galleryLight() = shot("gallery", false) { Gallery() }

    // ── Screens that need ViewModels: real ViewModels over mocked stores ─────────────

    private fun serversVm(): ServersViewModel {
        val servers = listOf(
            McpServer(name = "Notes", url = "https://notes.example.com/mcp"),
            McpServer(name = "Calendar", url = "https://calendar.example.com/mcp"),
            McpServer(name = "Weather", url = "https://weather.example.com/mcp", enabled = true),
        )
        val states = listOf(
            McpServerState(servers[0], connected = true),
            McpServerState(servers[1], connected = false, reconnecting = true, reconnectAttempt = 2),
            McpServerState(servers[2], connected = false, error = "Connection refused"),
        )
        val store = mock<McpServerStore> { on { this.servers } doReturn MutableStateFlow(servers) }
        val manager = mock<McpManager> { on { this.states } doReturn MutableStateFlow(states) }
        return ServersViewModel(store, manager)
    }

    private fun modelsVm(): ModelsViewModel {
        val dir = Files.createTempDirectory("models").toFile()
        val files = listOf("gemma-3n-E2B-it-int4.litertlm", "qwen2.5-1.5b-instruct.litertlm").map {
            File(dir, it).apply { RandomAccessFile(this, "rw").use { f -> f.setLength(2_600_000L) } }
        }
        val tokens = mock<TokenStore> { on { token } doReturn "" }
        return ModelsViewModel(HuggingFaceRepository { "" }, tokens, dir, { files }, { true }, {})
    }

    private fun settingsVms(): Triple<SoulViewModel, MemoryViewModel, SettingsViewModel> {
        val soulStore = mock<SoulStore> { on { soul } doReturn flowOf(SoulStore.DEFAULT_SOUL) }
        val repo = mock<MemoryRepository> {
            on { memories } doReturn MutableStateFlow(
                listOf(Memory("Prefers short answers", "preference"), Memory("Lives in Pune", "fact"), Memory("Allergic to peanuts", "health", hitCount = 4)),
            )
        }
        val settings = mock<SettingsStore> { on { this.settings } doReturn MutableStateFlow(AppSettings(webToolsEnabled = true)) }
        val approvals = mock<ToolApprovalStore> { on { alwaysAllowed } doReturn MutableStateFlow(setOf("set_alarm", "sampling:Notes")) }
        return Triple(SoulViewModel(soulStore), MemoryViewModel(repo), SettingsViewModel(settings, approvals))
    }

    @Test fun toolsDark() = shot("tools", true) { ServersScreen(serversVm(), Modifier.padding(top = 36.dp)) }
    @Test fun toolsLight() = shot("tools", false) { ServersScreen(serversVm(), Modifier.padding(top = 36.dp)) }
    @Test fun modelsDark() = shot("models", true) { ModelsScreen(modelsVm(), Modifier.padding(top = 36.dp)) }
    @Test fun modelsLight() = shot("models", false) { ModelsScreen(modelsVm(), Modifier.padding(top = 36.dp)) }
    @Test fun settingsDark() = shot("settings", true) { val (a, b, c) = settingsVms(); SettingsScreen(a, b, c, Modifier.padding(top = 36.dp)) }
    @Test fun settingsLight() = shot("settings", false) { val (a, b, c) = settingsVms(); SettingsScreen(a, b, c, Modifier.padding(top = 36.dp)) }
    @Test fun personalityDark() = shot("personality", true) { PersonalityPage(settingsVms().first, {}, Modifier.padding(top = 36.dp)) }
    @Test fun memoryDark() = shot("memory", true) { MemoryPage(settingsVms().second, {}, Modifier.padding(top = 36.dp)) }

    // ── The real shell with system bars; the keyboard cases are regression tests for the "squashed chat" bug ──
    @Test fun shellEmptyLight() = shotInsets("shell-empty", false, 0, shell(ChatUiState.Ready()))
    @Test fun shellConvoLight() = shotInsets("shell-convo", false, 0, shell(convo))
    @Test fun shellEmptyDark() = shotInsets("shell-empty", true, 0, shell(ChatUiState.Ready()))
    @Test fun shellEmptyKeyboardDark() = shotInsets("shell-empty-keyboard", true, 330, shell(ChatUiState.Ready()))
    @Test fun shellConvoKeyboardDark() = shotInsets("shell-convo-keyboard", true, 330, shell(convo))

    // ── Stress: small phone (320x640dp) with the system font at 160% ──
    private fun stress(name: String, content: @Composable () -> Unit) = shotInsets("stress-$name", true, 0, content, stress = true)
    @Test fun stressChatEmpty() = stress("chat-empty", shell(ChatUiState.Ready()))
    @Test fun stressChatConvo() = stress("chat-convo", shell(convo))
    @Test fun stressChatKeyboard() = shotInsets("stress-chat-keyboard", true, 260, shell(convo), stress = true)
    @Test fun stressSettings() = stress("settings") { val (a, b, c) = settingsVms(); SettingsScreen(a, b, c, Modifier.padding(top = 36.dp)) }
    @Test fun stressTools() = stress("tools") { ServersScreen(serversVm(), Modifier.padding(top = 36.dp)) }
    @Test fun stressModels() = stress("models") { ModelsScreen(modelsVm(), Modifier.padding(top = 36.dp)) }
}
