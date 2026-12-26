package com.mcplocal.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SoulStoreTest {

    @Test
    fun `every preset round-trips through extraOf and compose`() {
        SoulStore.PRESETS.forEach { preset ->
            val extra = SoulStore.extraOf(preset.prompt)
            assertEquals(preset.name, preset.prompt, SoulStore.compose(extra!!))
        }
    }

    @Test
    fun `blank extra composes to the default soul`() {
        assertEquals(SoulStore.DEFAULT_SOUL, SoulStore.compose("   "))
        assertEquals("", SoulStore.extraOf(SoulStore.DEFAULT_SOUL))
    }

    @Test
    fun `a soul from the old editor that replaced the rules is detected`() {
        assertNull(SoulStore.extraOf("You are a pirate."))
    }

    @Test
    fun `custom instructions keep the built-in rules`() {
        val soul = SoulStore.compose("Call me Sam.")
        assertEquals(true, soul.startsWith(SoulStore.BASE_SOUL))
        assertEquals("Call me Sam.", SoulStore.extraOf(soul))
    }

    @Test
    fun `presets all have descriptions`() {
        SoulStore.PRESETS.forEach { assertEquals(true, it.description.isNotBlank()) }
    }
}
