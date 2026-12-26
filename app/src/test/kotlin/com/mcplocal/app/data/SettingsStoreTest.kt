package com.mcplocal.app.data

import android.content.Context
import java.io.File
import kotlin.io.path.createTempDirectory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class SettingsStoreTest {

    private lateinit var tempDir: File
    private lateinit var context: Context

    @Before
    fun setUp() {
        tempDir = createTempDirectory(prefix = "settings_store_test").toFile()
        context = mock(Context::class.java)
        `when`(context.filesDir).thenReturn(tempDir)
    }

    @Test
    fun `defaults are web tools off, heartbeat on, 8am to 10pm`() {
        val store = SettingsStore(context)
        val settings = store.settings.value
        assertFalse(settings.webToolsEnabled)
        assertEquals(true, settings.heartbeatEnabled)
        assertEquals(8, settings.quietHoursStart)
        assertEquals(22, settings.quietHoursEnd)
    }

    @Test
    fun `update persists and is visible from a new instance`() {
        val first = SettingsStore(context)
        first.update { it.copy(webToolsEnabled = true, quietHoursStart = 9) }

        val second = SettingsStore(context)

        assertEquals(true, second.settings.value.webToolsEnabled)
        assertEquals(9, second.settings.value.quietHoursStart)
    }

    @Test
    fun `corrupt settings file falls back to defaults instead of crashing`() {
        File(tempDir, "settings.json").writeText("{ not json")

        val store = SettingsStore(context)

        assertEquals(AppSettings(), store.settings.value)
        assertTrue(File(tempDir, "settings.json.corrupt").exists())
    }

    @Test
    fun `empty settings file falls back to defaults`() {
        File(tempDir, "settings.json").writeText("")
        assertEquals(AppSettings(), SettingsStore(context).settings.value)
    }

    @Test
    fun `out of range values are clamped on load`() {
        File(tempDir, "settings.json").writeText("""{"quietHoursStart":-5,"quietHoursEnd":99,"contextTokens":0}""")

        val settings = SettingsStore(context).settings.value

        assertEquals(0, settings.quietHoursStart)
        assertEquals(24, settings.quietHoursEnd)
        assertEquals(null, settings.contextTokens)
        assertEquals(8192, settings.resolvedContextTokens)
    }

    @Test
    fun `an older file without newer fields keeps defaults for them`() {
        File(tempDir, "settings.json").writeText("""{"webToolsEnabled":true}""")

        val settings = SettingsStore(context).settings.value

        assertTrue(settings.webToolsEnabled)
        assertEquals(8, settings.quietHoursStart)
        assertEquals(22, settings.quietHoursEnd)
    }

    @Test
    fun `reset restores defaults and persists them`() {
        val store = SettingsStore(context)
        store.update { it.copy(webToolsEnabled = true, contextTokens = 16384) }
        store.reset()

        assertEquals(AppSettings(), SettingsStore(context).settings.value)
    }

    @Test
    fun `concurrent updates are not lost`() {
        val store = SettingsStore(context)
        val threads = (1..8).map { n ->
            Thread { repeat(25) { store.update { s -> s.copy(quietHoursStart = (s.quietHoursStart + 1) % 24) } } }.also { it.start() }
        }
        threads.forEach { it.join() }

        assertEquals((8 + 8 * 25) % 24, store.settings.value.quietHoursStart)
    }

    @Test
    fun `hour windows handle midnight wrap and all-day`() {
        assertTrue(isHourActive(9, 8, 22))
        assertFalse(isHourActive(22, 8, 22))
        assertFalse(isHourActive(7, 8, 22))
        // overnight 22 -> 6
        assertTrue(isHourActive(23, 22, 6))
        assertTrue(isHourActive(3, 22, 6))
        assertFalse(isHourActive(6, 22, 6))
        assertFalse(isHourActive(12, 22, 6))
        // 8 -> midnight
        assertTrue(isHourActive(23, 8, 0))
        assertFalse(isHourActive(2, 8, 0))
        // equal = all day, 0..24 = all day
        assertTrue(isHourActive(5, 10, 10))
        assertTrue(isHourActive(23, 0, 24))
        assertTrue(isHourActive(0, 0, 24))
    }
}
