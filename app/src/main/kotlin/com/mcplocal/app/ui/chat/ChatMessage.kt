package com.mcplocal.app.ui.chat

import com.mcplocal.app.screens.Screen
import java.util.UUID

/** One entry in the chat: either plain text or a rendered interactive screen. */
sealed interface ChatContent {
    data class Text(val text: String) : ChatContent
    data class ScreenContent(val screen: Screen) : ChatContent
}

/** A single message bubble in the chat. [id] uniquely keys it in the list UI. */
data class ChatMessage(
    val role: Role,
    val content: ChatContent,
    val id: String = UUID.randomUUID().toString(),
) {
    enum class Role { USER, MODEL }

    companion object {
        /** Convenience for the overwhelmingly common plain-text case. */
        fun text(role: Role, text: String) = ChatMessage(role, ChatContent.Text(text))
    }
}
