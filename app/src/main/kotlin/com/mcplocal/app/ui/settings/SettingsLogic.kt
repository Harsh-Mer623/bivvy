package com.mcplocal.app.ui.settings

import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.Locale

/** Plain logic behind the Settings screens, kept free of Compose so it can be unit-tested. */

/** Conversation-length choices: label, token count (internal), plain description. */
internal data class ContextOption(val label: String, val tokens: Int, val blurb: String)

internal val CONTEXT_CHOICES = listOf(
    ContextOption("Short", 4096, "about 3,000 words"),
    ContextOption("Medium", 8192, "about 6,000 words"),
    ContextOption("Long", 16384, "about 12,000 words"),
)

/** Index of the choice matching [tokens]; falls back to the nearest one rather than silently showing "Short". */
internal fun contextChoiceIndex(tokens: Int): Int =
    CONTEXT_CHOICES.indices.minByOrNull { kotlin.math.abs(CONTEXT_CHOICES[it].tokens - tokens) } ?: 0

/** Phones with less memory than this struggle with the Long setting. */
internal const val LONG_CONTEXT_MIN_RAM_BYTES = 6L * 1024 * 1024 * 1024

/** A warning to show next to the length picker, or null when the choice suits this phone. */
internal fun contextRamWarning(tokens: Int, totalRamBytes: Long): String? =
    if (tokens >= 16384 && totalRamBytes in 1 until LONG_CONTEXT_MIN_RAM_BYTES) {
        "This phone has ${formatBytes(totalRamBytes)} of memory. Long can make replies slow or the model fail to load. Medium is safer."
    } else {
        null
    }

/** Hours offered in the From/Until pickers. */
internal val HOURS = (0..23).toList()

/** What the active window means in words, given raw start/end hours and a formatter for one hour. */
internal fun activeHoursSummary(start: Int, end: Int, format: (Int) -> String): String = when {
    start == end || (start <= 0 && end >= 24) -> "All day"
    start > end && end in 1..23 -> "${format(start)} to ${format(end % 24)} (overnight)"
    else -> "${format(start)} to ${format(end % 24)}"
}

/** "1.4 GB", "230 MB", "12 KB", "0 B". */
internal fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = -1
    while (value >= 1024 && unit < units.lastIndex) {
        value /= 1024
        unit++
    }
    val text = if (value >= 100) String.format(Locale.US, "%.0f", value) else String.format(Locale.US, "%.1f", value)
    return "$text ${units[unit]}"
}

/** How much private storage each kind of data uses. */
internal data class StorageUsage(val models: Long, val chat: Long, val memory: Long, val linuxTools: Long) {
    val total: Long get() = models + chat + memory + linuxTools

    companion object {
        /** Measures the app's private [filesDir] layout (models/, *.enc stores, sandbox/). */
        fun measure(filesDir: File): StorageUsage = StorageUsage(
            models = sizeOf(File(filesDir, "models")),
            chat = sizeOf(File(filesDir, "chat_history.json.enc")),
            memory = sizeOf(File(filesDir, "memories.json.enc")),
            linuxTools = sizeOf(File(filesDir, "sandbox")),
        )
    }
}

/** Total size of a file or folder. Never follows symlinks (the Linux rootfs is full of them) and ignores unreadable entries. */
internal fun sizeOf(file: File): Long {
    if (!file.exists()) return 0L
    var total = 0L
    try {
        Files.walkFileTree(
            file.toPath(),
            object : SimpleFileVisitor<Path>() {
                override fun visitFile(path: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (attrs.isRegularFile) total += attrs.size()
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(path: Path, exc: IOException): FileVisitResult = FileVisitResult.CONTINUE
            },
        )
    } catch (_: IOException) {
        // A partial total is fine for a display-only number.
    }
    return total
}

/** "1 thing remembered" / "3 things remembered". */
internal fun plural(count: Int, one: String, other: String): String = if (count == 1) "1 $one" else "$count $other"
