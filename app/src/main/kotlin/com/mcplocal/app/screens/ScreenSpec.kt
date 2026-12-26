package com.mcplocal.app.screens

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonClassDiscriminator

/** A model-generated interactive screen: a title plus an ordered list of components. */
@Serializable
data class Screen(val title: String, val components: List<ScreenComponent> = emptyList())

/**
 * One block inside a [Screen]. `chart` is deliberately not included in v1 —
 * no charting library is in this project's dependency graph, and the
 * architecture doc's core examples (dashboards, quizzes) don't need it.
 */
@OptIn(ExperimentalSerializationApi::class)
@JsonClassDiscriminator("type")
@Serializable
sealed interface ScreenComponent {

    @Serializable
    @SerialName("card")
    data class Card(val title: String, val body: String) : ScreenComponent

    @Serializable
    @SerialName("stat")
    data class Stat(val label: String, val value: String) : ScreenComponent

    @Serializable
    @SerialName("list")
    data class ListBlock(val items: List<String> = emptyList()) : ScreenComponent

    @Serializable
    @SerialName("choice")
    data class Choice(val prompt: String, val buttons: List<String> = emptyList()) : ScreenComponent
}
