package com.mcplocal.app.sandbox

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Downloads a file over plain `HttpURLConnection` with progress callbacks —
 * the same approach [com.mcplocal.app.data.HuggingFaceRepository] already
 * uses for large model downloads, reused here instead of introducing a
 * second HTTP client pattern for what is otherwise the same job.
 */
object RootfsDownloader {

    /**
     * Downloads [url] to [destination] and verifies it against the SHA-256 published next to it
     * (`<url>.sha256`, as Alpine does). The rootfs is later executed under proot, so an
     * unverified or tampered tarball would mean arbitrary code in the app's sandbox; a
     * missing or mismatching checksum fails the download instead.
     */
    suspend fun download(url: String, destination: File, onProgress: suspend (receivedBytes: Long, totalBytes: Long) -> Unit) {
        destination.parentFile?.mkdirs()
        val partial = File(destination.parentFile, destination.name + ".part")
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("Rootfs download failed: HTTP ${connection.responseCode} for $url")
            }
            val total = connection.contentLengthLong
            var received = 0L
            val buffer = ByteArray(BUFFER_SIZE_BYTES)
            val digest = MessageDigest.getInstance("SHA-256")
            connection.inputStream.use { source ->
                partial.outputStream().use { sink ->
                    while (true) {
                        val read = source.read(buffer)
                        if (read == -1) break
                        sink.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        received += read
                        onProgress(received, total)
                    }
                }
            }
            val expected = fetchExpectedSha256("$url.sha256")
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (!actual.equals(expected, ignoreCase = true)) {
                throw IOException("Rootfs checksum mismatch (expected $expected, got $actual); download discarded")
            }
            if (!partial.renameTo(destination)) {
                throw IOException("Could not finalize rootfs download")
            }
        } catch (t: Throwable) {
            partial.delete()
            throw t
        } finally {
            connection.disconnect()
        }
    }

    private fun fetchExpectedSha256(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IOException("Could not fetch rootfs checksum: HTTP ${connection.responseCode}")
            }
            return parseSha256(connection.inputStream.bufferedReader().use { it.readText().take(1024) })
        } finally {
            connection.disconnect()
        }
    }

    /** First whitespace-separated token of a `sha256sum`-style line, validated as 64 hex digits. */
    internal fun parseSha256(text: String): String {
        val token = text.trim().substringBefore(' ').substringBefore('\t').substringBefore('\n').trim()
        if (!Regex("[0-9a-fA-F]{64}").matches(token)) throw IOException("Malformed rootfs checksum file")
        return token.lowercase()
    }

    private const val BUFFER_SIZE_BYTES = 64 * 1024
    private const val CONNECT_TIMEOUT_MS = 15_000
    private const val READ_TIMEOUT_MS = 30_000
}
