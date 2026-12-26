package com.mcplocal.app.screens

import android.util.Log
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/**
 * Tolerant parser for model-generated screen specs. Never throws: a
 * malformed spec (truncated JSON, unknown component type, wrong field
 * type) renders nothing rather than crashing the chat turn — required by
 * this project's verification checklist.
 */
object ScreenSpecParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun parse(rawJson: String): Screen? {
        if (rawJson.isBlank()) return null
        return try {
            json.decodeFromString(Screen.serializer(), rawJson)
        } catch (e: SerializationException) {
            Log.w(TAG, "Malformed screen spec, rendering nothing: ${e.message}")
            null
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Malformed screen spec, rendering nothing: ${e.message}")
            null
        }
    }

    private const val TAG = "ScreenSpecParser"
}
