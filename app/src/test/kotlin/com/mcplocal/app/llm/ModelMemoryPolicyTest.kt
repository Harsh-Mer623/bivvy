package com.mcplocal.app.llm

import android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
import android.content.ComponentCallbacks2.TRIM_MEMORY_COMPLETE
import android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
import android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW
import android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE
import android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN
import java.io.File
import kotlin.io.path.createTempDirectory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelMemoryPolicyTest {

    @Test
    fun `visible app only gives up the model when critically low`() {
        assertEquals(TrimAction.NONE, ModelMemoryPolicy.decide(TRIM_MEMORY_RUNNING_MODERATE, uiVisible = true))
        assertEquals(TrimAction.NONE, ModelMemoryPolicy.decide(TRIM_MEMORY_RUNNING_LOW, uiVisible = true))
        assertEquals(TrimAction.UNLOAD_NOW, ModelMemoryPolicy.decide(TRIM_MEMORY_RUNNING_CRITICAL, uiVisible = true))
    }

    @Test
    fun `hiding the UI starts a grace period instead of an immediate unload`() {
        assertEquals(TrimAction.UNLOAD_AFTER_GRACE, ModelMemoryPolicy.decide(TRIM_MEMORY_UI_HIDDEN, uiVisible = false))
        assertEquals(TrimAction.UNLOAD_AFTER_GRACE, ModelMemoryPolicy.decide(TRIM_MEMORY_RUNNING_LOW, uiVisible = false))
    }

    @Test
    fun `hidden app under real pressure unloads now`() {
        assertEquals(TrimAction.UNLOAD_NOW, ModelMemoryPolicy.decide(TRIM_MEMORY_RUNNING_CRITICAL, uiVisible = false))
        assertEquals(TrimAction.UNLOAD_NOW, ModelMemoryPolicy.decide(TRIM_MEMORY_BACKGROUND, uiVisible = false))
        assertEquals(TrimAction.UNLOAD_NOW, ModelMemoryPolicy.decide(TRIM_MEMORY_COMPLETE, uiVisible = false))
    }

    @Test
    fun `engine cache cleanup removes only caches of models that no longer exist`() {
        val models = createTempDirectory("models").toFile()
        val cache = createTempDirectory("cache").toFile()
        File(models, "kept.litertlm").writeText("m")
        val keptCache = File(cache, "kept.litertlm_1_2_mldrift_program_cache.bin").apply { writeText("c") }
        val orphan = File(cache, "gone.litertlm_9_9_mldrift_weight_cache.bin").apply { writeText("c") }
        val unrelated = File(cache, "something_else.tmp").apply { writeText("c") }

        assertEquals(1, EngineCache.removeOrphans(cache, models))

        assertTrue(keptCache.exists())
        assertFalse(orphan.exists())
        assertTrue(unrelated.exists())
        assertEquals(1, EngineCache.clear(cache))
        assertFalse(keptCache.exists())
        assertTrue(unrelated.exists())
    }
}
