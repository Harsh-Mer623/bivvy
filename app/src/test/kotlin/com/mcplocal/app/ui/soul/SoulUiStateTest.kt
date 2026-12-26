package com.mcplocal.app.ui.soul

import com.mcplocal.app.data.SoulStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SoulUiStateTest {

    @Test
    fun `fresh state is the default preset and not dirty`() {
        val s = SoulUiState()
        assertFalse(s.dirty)
        assertFalse(s.canSave)
        assertEquals("Default", s.draftPresetName)
        assertEquals("Default", s.savedName)
    }

    @Test
    fun `editing the extra text makes it dirty, custom and savable`() {
        val s = SoulUiState(extra = "Call me Sam.")
        assertTrue(s.dirty)
        assertTrue(s.canSave)
        assertNull(s.draftPresetName)
        assertEquals("Default", s.savedName)
    }

    @Test
    fun `picking a preset's text matches that preset`() {
        val tutor = SoulStore.PRESETS.first { it.name == "Tutor" }
        val s = SoulUiState(extra = SoulStore.extraOf(tutor.prompt).orEmpty())
        assertEquals("Tutor", s.draftPresetName)
        assertTrue(s.dirty)
    }

    @Test
    fun `a saved custom personality is named Custom`() {
        val s = SoulUiState(saved = SoulStore.compose("Be a pirate."), extra = "Be a pirate.")
        assertEquals("Custom", s.savedName)
        assertFalse(s.dirty)
    }

    @Test
    fun `legacy replace-everything text is used as is`() {
        val s = SoulUiState(saved = "You are a pirate.", extra = "You are a pirate.", replacesBase = true)
        assertEquals("You are a pirate.", s.draftSoul)
        assertFalse(s.dirty)
    }

    @Test
    fun `starter ideas are appended once on their own line`() {
        assertEquals("Hello", appendLine("", "Hello"))
        assertEquals("A\nB", appendLine("A", "B"))
        assertEquals("A\nB", appendLine("A\nB", "B"))
    }
}
