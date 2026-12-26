package com.mcplocal.app.ui.settings

import kotlin.io.path.createTempDirectory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsLogicTest {

    @Test
    fun `bytes are formatted for people`() {
        assertEquals("0 B", formatBytes(0))
        assertEquals("512 B", formatBytes(512))
        assertEquals("1.0 KB", formatBytes(1024))
        assertEquals("1.5 MB", formatBytes(1_572_864))
        assertEquals("3.2 GB", formatBytes((3.2 * 1024 * 1024 * 1024).toLong()))
        assertEquals("230 MB", formatBytes(230L * 1024 * 1024))
    }

    @Test
    fun `context length maps to the nearest choice, never silently to Short`() {
        assertEquals(0, contextChoiceIndex(4096))
        assertEquals(1, contextChoiceIndex(8192))
        assertEquals(2, contextChoiceIndex(16384))
        assertEquals(1, contextChoiceIndex(7000))
        assertEquals(2, contextChoiceIndex(20000))
    }

    @Test
    fun `Long on a small phone gets a warning, Medium does not`() {
        val gb = 1024L * 1024 * 1024
        assertNotNull(contextRamWarning(16384, 4 * gb))
        assertNull(contextRamWarning(16384, 8 * gb))
        assertNull(contextRamWarning(8192, 4 * gb))
        assertNull(contextRamWarning(16384, 0))
    }

    @Test
    fun `active hours are summarised including overnight and all day`() {
        val f: (Int) -> String = { "$it:00" }
        assertEquals("8:00 to 22:00", activeHoursSummary(8, 22, f))
        assertEquals("22:00 to 6:00 (overnight)", activeHoursSummary(22, 6, f))
        assertEquals("8:00 to 0:00", activeHoursSummary(8, 0, f))
        assertEquals("All day", activeHoursSummary(0, 24, f))
        assertEquals("All day", activeHoursSummary(9, 9, f))
    }

    @Test
    fun `folder size sums files and ignores missing paths`() {
        val dir = createTempDirectory("size_test").toFile()
        java.io.File(dir, "a").writeBytes(ByteArray(100))
        java.io.File(dir, "sub").mkdirs()
        java.io.File(dir, "sub/b").writeBytes(ByteArray(50))

        assertEquals(150L, sizeOf(dir))
        assertEquals(0L, sizeOf(java.io.File(dir, "nope")))
    }

    @Test
    fun `storage usage measures the known layout`() {
        val dir = createTempDirectory("usage_test").toFile()
        java.io.File(dir, "models").mkdirs()
        java.io.File(dir, "models/m.litertlm").writeBytes(ByteArray(1000))
        java.io.File(dir, "memories.json.enc").writeBytes(ByteArray(20))
        java.io.File(dir, "chat_history.json.enc").writeBytes(ByteArray(30))

        val usage = StorageUsage.measure(dir)

        assertEquals(1000L, usage.models)
        assertEquals(20L, usage.memory)
        assertEquals(30L, usage.chat)
        assertEquals(0L, usage.linuxTools)
        assertEquals(1050L, usage.total)
    }

    @Test
    fun `plural picks the right form`() {
        assertEquals("1 memory", plural(1, "memory", "memories"))
        assertEquals("0 memories", plural(0, "memory", "memories"))
        assertEquals("5 memories", plural(5, "memory", "memories"))
    }
}
