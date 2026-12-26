package com.mcplocal.app.model

import com.mcplocal.app.data.HfModelFile
import java.io.File
import java.util.Locale

/**
 * Curated Hugging Face repos shown in the Models tab. File lists and exact sizes are
 * fetched live from the HF API (so nothing rots); [approxBytes] is only what we show
 * before that answer arrives or when the phone is offline.
 *
 * @param matchPrefixes lower-case file-name stems that identify this model on disk,
 *   so a file already on the phone is recognised as this catalog entry.
 * @param minRamGb total memory (as Android reports it, so an "8 GB" phone is ~7.5)
 *   below which the model is likely to be slow or fail to load.
 */
data class CatalogModel(
    val repoId: String,
    val displayName: String,
    val description: String,
    val needsToken: Boolean,
    val approxBytes: Long,
    val minRamGb: Double,
    val matchPrefixes: List<String>,
)

/**
 * Filters out `.litertlm` variants this app cannot run well or at all.
 *
 * HF repos under `litert-community` mix multiple hardware targets into one
 * file list — general (CPU), `-gpu`, a browser/WASM `-web` build, and
 * per-chip NPU builds (Tensor G5, Qualcomm, Intel, MediaTek). [LiteRtLmEngine]
 * only ever requests [Backend.GPU] or [Backend.CPU], so:
 * - `-web` files are never usable on Android at all (a different runtime
 *   target entirely) — verified against the actual HF repo listing, where
 *   `gemma-4-E2B-it-web.litertlm` is explicitly documented as the
 *   browser/WASM build.
 * - Per-chip NPU builds are compiled/quantized for that exact chip's NPU
 *   delegate; loading one on a non-matching device (or with this engine's
 *   GPU/CPU-only backend selection, which never asks for NPU) is unreliable.
 * General and `-gpu` files are always safe: those are exactly the two
 * backends this engine tries, in that order.
 */
fun isAndroidSuitableModelFile(fileName: String): Boolean {
    val lower = fileName.lowercase()
    return EXCLUDED_FILENAME_KEYWORDS.none { keyword -> lower.contains(keyword) }
}

private val EXCLUDED_FILENAME_KEYWORDS = listOf(
    "web", "tensor", "qualcomm", "intel", "mediatek", "npu", "coreai",
    // Per-chip suffixes that don't spell out the vendor.
    ".mt69", ".sm8", "qcs", "_lnl", "_ptl",
)

val MODEL_CATALOG = listOf(
    CatalogModel(
        repoId = "litert-community/gemma-4-E2B-it-litert-lm",
        displayName = "Gemma 4 E2B",
        description = "The best all-round pick. Good answers and runs well on most phones.",
        needsToken = false,
        approxBytes = 2_481_831_936L,
        minRamGb = 5.0,
        matchPrefixes = listOf("gemma-4-e2b-it"),
    ),
    CatalogModel(
        repoId = "litert-community/gemma-4-E4B-it-litert-lm",
        displayName = "Gemma 4 E4B",
        description = "Smarter answers, but slower. Made for high-end phones with 12 GB of memory.",
        needsToken = false,
        approxBytes = 3_486_040_064L,
        minRamGb = 10.5,
        matchPrefixes = listOf("gemma-4-e4b-it"),
    ),
    CatalogModel(
        repoId = "litert-community/Qwen3-1.7B",
        displayName = "Qwen3 1.7B",
        description = "A lighter alternative to Gemma. Good with many languages.",
        needsToken = false,
        approxBytes = 1_754_890_240L,
        minRamGb = 4.0,
        matchPrefixes = listOf("qwen3_1.7b", "qwen3-1.7b"),
    ),
    CatalogModel(
        repoId = "litert-community/Qwen3-0.6B",
        displayName = "Qwen3 0.6B",
        description = "Smallest and fastest, with simpler answers. For older or low-memory phones.",
        needsToken = false,
        approxBytes = 613_722_264L,
        minRamGb = 0.0,
        matchPrefixes = listOf("qwen3_0.6b", "qwen3-0.6b"),
    ),
)

/** Id of the model new users should get on a phone this size (never one that needs an account). */
private const val DEFAULT_REPO = "litert-community/gemma-4-E2B-it-litert-lm"
private const val SMALL_REPO = "litert-community/Qwen3-0.6B"

/** Below this much reported memory, even the default model is a poor first experience. */
const val SMALL_PHONE_RAM_GB = 5.0

private const val BYTES_PER_GB = 1_000_000_000.0

fun ramGb(totalRamBytes: Long): Double = totalRamBytes / BYTES_PER_GB

/**
 * The ONE model to put in front of someone with no model. Phones with 5 GB or more
 * (as reported — a "6 GB" phone shows ~5.5) get Gemma 4 E2B; smaller ones get the tiny
 * Qwen3. The bigger E4B is deliberately never the headline: it is slower and most
 * people are better served by E2B; it is offered under "More models" instead.
 * An unknown amount of memory (<= 0) is treated as a normal phone.
 */
fun recommendedModel(totalRamBytes: Long, catalog: List<CatalogModel> = MODEL_CATALOG): CatalogModel {
    val repo = if (totalRamBytes > 0 && ramGb(totalRamBytes) < SMALL_PHONE_RAM_GB) SMALL_REPO else DEFAULT_REPO
    return catalog.firstOrNull { it.repoId == repo } ?: catalog.first()
}

/** How well a model should run on this phone. */
enum class ModelFit { Good, Tight }

fun modelFit(model: CatalogModel, totalRamBytes: Long): ModelFit =
    if (totalRamBytes > 0 && ramGb(totalRamBytes) < model.minRamGb) ModelFit.Tight else ModelFit.Good

/** True for a model the phone has plenty of room for and that beats the headline pick. */
fun isUpgradeFor(model: CatalogModel, totalRamBytes: Long): Boolean =
    model.repoId == "litert-community/gemma-4-E4B-it-litert-lm" &&
        totalRamBytes > 0 && ramGb(totalRamBytes) >= model.minRamGb

/**
 * Chooses the single file to download from a repo listing, without asking the user.
 * Order of preference: the plain general file (verified to load on this app's GPU path),
 * then a `-gpu` build, then any other quantisation, then the smallest. Browser and
 * chip-specific builds are never chosen. Null when nothing suitable exists.
 */
fun pickBestFile(files: List<HfModelFile>): HfModelFile? {
    val suitable = files.filter { it.fileName.endsWith(".litertlm", ignoreCase = true) && isAndroidSuitableModelFile(it.fileName) }
    if (suitable.isEmpty()) return null
    fun rank(f: HfModelFile): Int {
        val n = f.fileName.lowercase()
        return when {
            n.contains("dynamic") || n.contains("_wi4") || n.contains("mixed") -> 2
            n.contains("-gpu") -> 1
            else -> 0
        }
    }
    return suitable.sortedWith(compareBy<HfModelFile>({ rank(it) }, { it.sizeBytes })).first()
}

/** Which catalog entry a file already on the phone belongs to, matched by file name. */
fun catalogMatchFor(fileName: String, catalog: List<CatalogModel> = MODEL_CATALOG): CatalogModel? {
    val stem = fileName.removeSuffix(".part").removeSuffix(".litertlm").lowercase()
    return catalog.firstOrNull { model ->
        model.matchPrefixes.any { prefix ->
            stem.startsWith(prefix) && (stem.length == prefix.length || !stem[prefix.length].isLetterOrDigit())
        }
    }
}

private val NOISE_TOKENS = setOf("it", "litertlm", "litert", "lm", "instruct", "afp32")
private val VARIANT_TOKENS = setOf("gpu", "web", "npu")

/**
 * A file name a person can read: `gemma-4-E2B-it.litertlm` -> "Gemma 4 E2B",
 * `Qwen3_1.7B` -> "Qwen3 1.7B". Catalog models use their curated name.
 */
fun humanModelName(fileName: String, catalog: List<CatalogModel> = MODEL_CATALOG): String {
    catalogMatchFor(fileName, catalog)?.let { return it.displayName }
    val stem = fileName.removeSuffix(".part").removeSuffix(".litertlm")
    val tokens = stem.split('-', '_', ' ')
        .filter { it.isNotBlank() }
        .filter { it.lowercase() !in NOISE_TOKENS && it.lowercase() !in VARIANT_TOKENS }
        .map { t -> if (t.all { it.isLowerCase() || !it.isLetter() } && t.first().isLetter()) t.replaceFirstChar { it.titlecase(Locale.US) } else t }
    return tokens.joinToString(" ").ifBlank { stem }
}

/** Small secondary detail for a file name: which build it is, when that matters. */
fun modelBuildNote(fileName: String): String? {
    val lower = fileName.lowercase()
    return when {
        lower.contains("-gpu") -> "GPU build"
        !isAndroidSuitableModelFile(fileName) -> "Not for this app"
        else -> null
    }
}

/** Whether a catalog model is not on the phone, being fetched, on the phone, or running. */
sealed interface CatalogModelState {
    data object NotDownloaded : CatalogModelState
    data class Downloading(val fraction: Float) : CatalogModelState
    data class Downloaded(val file: File) : CatalogModelState
    data class InUse(val file: File) : CatalogModelState
}

/**
 * Single source of truth for "where is this catalog model right now": downloading beats
 * everything, then in-use, then downloaded (an in-use file is preferred when several variants exist).
 */
fun catalogModelState(
    model: CatalogModel,
    downloaded: List<File>,
    loadedName: String?,
    downloadingRepoId: String?,
    downloadFraction: Float,
    catalog: List<CatalogModel> = MODEL_CATALOG,
): CatalogModelState {
    if (downloadingRepoId == model.repoId) return CatalogModelState.Downloading(downloadFraction)
    val mine = downloaded.filter { isAndroidSuitableModelFile(it.name) && catalogMatchFor(it.name, catalog) == model }
    mine.firstOrNull { it.nameWithoutExtension == loadedName }?.let { return CatalogModelState.InUse(it) }
    mine.firstOrNull()?.let { return CatalogModelState.Downloaded(it) }
    return CatalogModelState.NotDownloaded
}

/**
 * Cheap corruption check. [remoteSizes] maps file name -> size HF reports for it.
 * A file much smaller than a real model, or one whose size disagrees with the listing,
 * is an interrupted copy or download. Files we know nothing about are given the benefit of the doubt.
 */
fun isLikelyIncomplete(file: File, remoteSizes: Map<String, Long>): Boolean = isLikelyIncomplete(file.name, file.length(), remoteSizes)

fun isLikelyIncomplete(fileName: String, length: Long, remoteSizes: Map<String, Long>): Boolean {
    if (length < MIN_PLAUSIBLE_MODEL_BYTES) return true
    val expected = remoteSizes[fileName] ?: return false
    return expected > 0 && expected != length
}

private const val MIN_PLAUSIBLE_MODEL_BYTES = 10L * 1024 * 1024

/** "2.5 GB" / "614 MB" — decimal units, like Hugging Face and Play Store show. */
fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> String.format(Locale.US, "%.1f GB", bytes / 1_000_000_000.0)
    bytes >= 1_000_000 -> String.format(Locale.US, "%.0f MB", bytes / 1_000_000.0)
    bytes > 0 -> "<1 MB"
    else -> "0 MB"
}
