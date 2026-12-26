package com.mcplocal.app.model

import com.mcplocal.app.data.HfModelFile
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelCatalogTest {

    private val gb = 1_000_000_000L
    private val e2b = MODEL_CATALOG.first { it.displayName == "Gemma 4 E2B" }
    private val e4b = MODEL_CATALOG.first { it.displayName == "Gemma 4 E4B" }
    private val qwenSmall = MODEL_CATALOG.first { it.displayName == "Qwen3 0.6B" }

    private fun f(name: String, size: Long = 1) = HfModelFile(name, size)

    // ── recommendation ──
    @Test fun `small phone gets the tiny model`() = assertEquals(qwenSmall, recommendedModel(4 * gb))
    @Test fun `typical phone gets Gemma E2B`() {
        assertEquals(e2b, recommendedModel(7_600_000_000L))
        assertEquals(e2b, recommendedModel(5_600_000_000L)) // a "6 GB" phone reports ~5.6
    }
    @Test fun `flagship still gets E2B as the headline`() = assertEquals(e2b, recommendedModel(15 * gb))
    @Test fun `unknown memory is treated as a normal phone`() = assertEquals(e2b, recommendedModel(0))
    @Test fun `catalog never headlines a model that needs a token`() {
        listOf(0L, 3 * gb, 8 * gb, 16 * gb).forEach { assertFalse(recommendedModel(it).needsToken) }
    }

    @Test fun `fit and upgrade hints follow memory`() {
        assertEquals(ModelFit.Tight, modelFit(e4b, 7_600_000_000L))
        assertEquals(ModelFit.Good, modelFit(e4b, 11_500_000_000L))
        assertEquals(ModelFit.Good, modelFit(e2b, 7_600_000_000L))
        assertFalse(isUpgradeFor(e4b, 7_600_000_000L))
        assertTrue(isUpgradeFor(e4b, 11_500_000_000L))
        assertFalse(isUpgradeFor(e2b, 15 * gb))
    }

    // ── file picking ──
    @Test fun `prefers the plain general file over gpu and chip builds`() {
        val files = listOf(
            f("gemma-4-E2B-it-gpu.litertlm", 2_386_877_044),
            f("gemma-4-E2B-it-web.litertlm", 2_008_432_640),
            f("gemma-4-E2B-it.litertlm", 2_481_831_936),
            f("gemma-4-E2B-it_Google_Tensor_G5.litertlm", 3_206_299_658),
            f("gemma-4-E2B-it_NPU_Uncompiled.litertlm", 2_614_578_293),
            f("gemma-4-E2B-it_coreai_4k.litertlm", 3_193_123_456),
            f("gemma-4-E2B-it_intel_LNL.litertlm", 2_960_506_880),
            f("gemma-4-E2B-it_Qualcomm_QCS8275.litertlm", 2_722_352_245),
        )
        assertEquals("gemma-4-E2B-it.litertlm", pickBestFile(files)?.fileName)
    }

    @Test fun `falls back to gpu build when no plain file`() =
        assertEquals("a-gpu.litertlm", pickBestFile(listOf(f("a-gpu.litertlm", 5), f("a-web.litertlm", 1)))?.fileName)

    @Test fun `plain Qwen beats the dynamic int4 export`() {
        val files = listOf(f("Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm", 977_184_032), f("Qwen3_1.7B.litertlm", 1_754_890_240))
        assertEquals("Qwen3_1.7B.litertlm", pickBestFile(files)?.fileName)
    }

    @Test fun `nothing suitable gives null`() {
        assertNull(pickBestFile(listOf(f("m-web.litertlm"), f("m.task"), f("m.mediatek.mt6993.litertlm"))))
        assertNull(pickBestFile(emptyList()))
    }

    @Test fun `chip specific names are rejected`() {
        listOf(
            "gemma3-270m-it-q8.qualcomm.sm8550.litertlm",
            "gemma3-270m-it-q8.mediatek.mt6991.litertlm",
            "gemma-4-E2B-it_coreai_4k_32k.litertlm",
            "gemma-4-E2B-it_intel_PTL.litertlm",
        ).forEach { assertFalse(it, isAndroidSuitableModelFile(it)) }
        assertTrue(isAndroidSuitableModelFile("gemma-4-E2B-it.litertlm"))
        assertTrue(isAndroidSuitableModelFile("gemma-4-E2B-it-gpu.litertlm"))
    }

    // ── names ──
    @Test fun `humanizes catalog and unknown files`() {
        assertEquals("Gemma 4 E2B", humanModelName("gemma-4-E2B-it.litertlm"))
        assertEquals("Gemma 4 E2B", humanModelName("gemma-4-E2B-it-gpu.litertlm"))
        assertEquals("Gemma 4 E4B", humanModelName("gemma-4-E4B-it"))
        assertEquals("Qwen3 1.7B", humanModelName("Qwen3_1.7B.litertlm"))
        assertEquals("Qwen3 1.7B", humanModelName("Qwen3-1.7B_dynamic_wi4b32_afp32.litertlm"))
        assertEquals("My Finetune V2", humanModelName("my-finetune-v2.litertlm"))
        assertEquals("Gemma3 270m Q8", humanModelName("gemma3-270m-it-q8.litertlm"))
    }

    @Test fun `catalog matching does not confuse E2B and E4B`() {
        assertEquals(e2b, catalogMatchFor("gemma-4-E2B-it.litertlm"))
        assertEquals(e4b, catalogMatchFor("gemma-4-E4B-it-gpu.litertlm"))
        assertNull(catalogMatchFor("gemma-4-E40B-it.litertlm"))
        assertNull(catalogMatchFor("something-else.litertlm"))
    }

    @Test fun `build note`() {
        assertEquals("GPU build", modelBuildNote("x-gpu.litertlm"))
        assertNull(modelBuildNote("x.litertlm"))
    }

    // ── card state ──
    private fun state(downloaded: List<String>, loaded: String? = null, dlRepo: String? = null, frac: Float = 0f, model: CatalogModel = e2b) =
        catalogModelState(model, downloaded.map { File(it) }, loaded, dlRepo, frac)

    @Test fun `not downloaded`() = assertEquals(CatalogModelState.NotDownloaded, state(emptyList()))

    @Test fun `downloaded file is matched to its catalog entry`() {
        val s = state(listOf("gemma-4-E2B-it.litertlm"))
        assertTrue(s is CatalogModelState.Downloaded)
        assertEquals(CatalogModelState.NotDownloaded, state(listOf("gemma-4-E2B-it.litertlm"), model = e4b))
    }

    @Test fun `in use beats downloaded and picks the running variant`() {
        val s = state(listOf("gemma-4-E2B-it.litertlm", "gemma-4-E2B-it-gpu.litertlm"), loaded = "gemma-4-E2B-it-gpu")
        assertEquals(CatalogModelState.InUse(File("gemma-4-E2B-it-gpu.litertlm")), s)
    }

    @Test fun `downloading beats everything`() {
        val s = state(listOf("gemma-4-E2B-it.litertlm"), loaded = "gemma-4-E2B-it", dlRepo = e2b.repoId, frac = 0.4f)
        assertEquals(CatalogModelState.Downloading(0.4f), s)
    }

    @Test fun `unsuitable files never count as downloaded`() =
        assertEquals(CatalogModelState.NotDownloaded, state(listOf("gemma-4-E2B-it-web.litertlm")))

    // ── integrity ──
    @Test fun `size mismatch is incomplete`() {
        val remote = mapOf("m.litertlm" to 2_000_000_000L)
        assertTrue(isLikelyIncomplete("m.litertlm", 1_500_000_000L, remote))
        assertFalse(isLikelyIncomplete("m.litertlm", 2_000_000_000L, remote))
        assertFalse(isLikelyIncomplete("imported.litertlm", 500_000_000L, remote)) // unknown file: benefit of the doubt
        assertTrue(isLikelyIncomplete("tiny.litertlm", 1_000L, emptyMap()))
    }

    @Test fun `formats sizes`() {
        assertEquals("2.5 GB", formatBytes(2_481_831_936L))
        assertEquals("614 MB", formatBytes(613_722_264L))
    }
}
