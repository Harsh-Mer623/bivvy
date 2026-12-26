package com.mcplocal.app.data

import android.content.Context
import com.mcplocal.app.data.secure.SecretKeyProvider
import com.mcplocal.app.screens.Screen
import com.mcplocal.app.ui.chat.ChatContent
import com.mcplocal.app.ui.chat.ChatMessage
import java.io.File
import javax.crypto.KeyGenerator
import kotlin.io.path.createTempDirectory
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class ChatHistoryStoreTest {

    private lateinit var tempDir: File
    private lateinit var context: Context

    // JVM tests have no Android Keystore; a software AES key exercises the same encryption path.
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val keyProvider = SecretKeyProvider { key }

    @Before
    fun setUp() {
        tempDir = createTempDirectory(prefix = "chat_history_test").toFile()
        context = mock(Context::class.java)
        `when`(context.filesDir).thenReturn(tempDir)
    }

    @Test
    fun `a text message round-trips through save and load`() {
        val message = ChatMessage.text(ChatMessage.Role.USER, "hello there")
        val first = ChatHistoryStore(context, keyProvider)
        first.replaceAll(listOf(message))
        first.flush() // writes happen on a background thread

        val second = ChatHistoryStore(context, keyProvider)

        assertEquals(listOf(message), second.messages.value)
    }

    @Test
    fun `a screen message round-trips through save and load`() {
        val screen = Screen(title = "Quiz", components = emptyList())
        val message = ChatMessage(ChatMessage.Role.MODEL, ChatContent.ScreenContent(screen), id = "fixed-id")
        val first = ChatHistoryStore(context, keyProvider)
        first.replaceAll(listOf(message))
        first.flush() // writes happen on a background thread

        val second = ChatHistoryStore(context, keyProvider)

        assertEquals(listOf(message), second.messages.value)
    }

    @Test
    fun `only the newest messages are kept and a corrupt file starts empty`() {
        val store = ChatHistoryStore(context, keyProvider)
        val many = (1..ChatHistoryStore.MAX_MESSAGES + 25).map { ChatMessage.text(ChatMessage.Role.USER, "m$it") }
        store.replaceAll(many)
        store.flush()

        val reloaded = ChatHistoryStore(context, keyProvider).messages.value
        assertEquals(ChatHistoryStore.MAX_MESSAGES, reloaded.size)
        assertEquals("m26", (reloaded.first().content as ChatContent.Text).text)

        File(tempDir, "chat_history.json.enc").writeBytes(byteArrayOf(1, 2, 3))
        assertEquals(emptyList<ChatMessage>(), ChatHistoryStore(context, keyProvider).messages.value)
    }
}
