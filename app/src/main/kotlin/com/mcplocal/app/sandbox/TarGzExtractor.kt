package com.mcplocal.app.sandbox

import java.io.File
import java.io.FileOutputStream
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream

/**
 * Extracts an Alpine rootfs `.tar.gz` into [destinationDir]. Uses
 * commons-compress rather than a hand-rolled tar reader: the Alpine
 * minirootfs archive has symlinks, device-file entries under `/dev`, and
 * mode bits (execute permission on every binary) that a minimal parser
 * would be easy to get subtly wrong — this is a one-shot bootstrap step
 * with no room for "close enough."
 */
object TarGzExtractor {

    fun extract(tarGzFile: File, destinationDir: File) {
        destinationDir.mkdirs()
        val canonicalDest = destinationDir.canonicalFile
        GzipCompressorInputStream(tarGzFile.inputStream().buffered()).use { gzip ->
            TarArchiveInputStream(gzip).use { tar ->
                var entry: TarArchiveEntry? = tar.nextEntry
                while (entry != null) {
                    extractEntry(tar, entry, canonicalDest)
                    entry = tar.nextEntry
                }
            }
        }
    }

    private fun extractEntry(tar: TarArchiveInputStream, entry: TarArchiveEntry, canonicalDest: File) {
        val target = resolveSafely(canonicalDest, entry.name) ?: return // path traversal guard, see below

        when {
            entry.isDirectory -> target.mkdirs()

            entry.isSymbolicLink -> {
                target.parentFile?.mkdirs()
                target.delete()
                runCatching { java.nio.file.Files.createSymbolicLink(target.toPath(), File(entry.linkName).toPath()) }
                // A failed symlink (e.g. dangling target written before its parent
                // exists) isn't fatal to the whole rootfs — Alpine's tree still works
                // without every symlink resolving immediately at extract time.
            }

            // proot's rootfs has no real device nodes; Alpine's archive still lists
            // /dev/console, /dev/null, etc. as char/block special entries. Skip them —
            // proot's --bind=/dev maps the host's real /dev over this directory anyway.
            entry.isCharacterDevice || entry.isBlockDevice || entry.isFIFO -> Unit

            else -> {
                target.parentFile?.mkdirs()
                FileOutputStream(target).use { out -> tar.copyTo(out) }
                @Suppress("MagicNumber")
                if (entry.mode and 0b001_000_000 != 0) target.setExecutable(true, false) // owner execute bit
            }
        }
    }

    /** Rejects a `../`-style entry that would write outside [canonicalDest] — a malicious or corrupt archive guard. */
    private fun resolveSafely(canonicalDest: File, entryName: String): File? {
        val candidate = File(canonicalDest, entryName).canonicalFile
        return if (candidate.path.startsWith(canonicalDest.path + File.separator) || candidate == canonicalDest) {
            candidate
        } else {
            null
        }
    }
}
