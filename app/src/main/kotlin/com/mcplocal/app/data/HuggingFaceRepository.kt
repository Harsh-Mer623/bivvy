package com.mcplocal.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** One downloadable file inside a Hugging Face repo. */
data class HfModelFile(
    val path: String,
    val sizeBytes: Long,
) {
    val fileName: String get() = path.substringAfterLast('/')
}

/** Emitted while a model file downloads. */
data class DownloadProgress(
    val fileName: String,
    val receivedBytes: Long,
    val totalBytes: Long,
) {
    val fraction: Float
        get() = if (totalBytes > 0) receivedBytes.toFloat() / totalBytes else 0f
}

/** Terminal event of a download: the finished file in app-private storage. */
data class DownloadCompleted(val file: File)

/**
 * Minimal Hugging Face client: lists repo files and downloads them with
 * progress. Uses HttpURLConnection so no extra dependency is added.
 */
class HuggingFaceRepository(private val tokenProvider: () -> String) {

    /**
     * Lists the `.litertlm` files in [repoId] (e.g. `litert-community/gemma-4-E2B-it-litert-lm`).
     *
     * @throws IOException on network or API errors (401/403 when the repo is gated).
     */
    suspend fun listModelFiles(
        repoId: String,
        revision: String = HfRepoRef.DEFAULT_REVISION,
        recursive: Boolean = false,
    ): List<HfModelFile> = withContext(Dispatchers.IO) {
        val suffix = if (recursive) "?recursive=true" else ""
        val connection = openConnection("https://huggingface.co/api/models/$repoId/tree/$revision$suffix")
        try {
            val code = connection.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                val hasToken = tokenProvider().isNotEmpty()
                throw IOException(
                    when (code) {
                        401 -> if (hasToken) {
                            "Hugging Face rejected your token for $repoId. Check the token, or that it can read this repo."
                        } else {
                            "$repoId is private or gated. Open \"Use your own model\", add a Hugging Face token and try again."
                        }
                        403 -> "Your token can't read $repoId. Accept the model's license on its Hugging Face page, or use a token with access."
                        // HF answers 404 for private repos when the caller has no access, so don't claim it's missing.
                        404 -> if (hasToken) "Couldn't find $repoId on Hugging Face (or your token can't see it)." else
                            "Couldn't find $repoId. If it's private, open \"Use your own model\" and add a Hugging Face token first."
                        else -> "Hugging Face API error $code"
                    },
                )
            }
            val entries = JSONArray(connection.inputStream.bufferedReader().readText())
            val files = buildList {
                for (i in 0 until entries.length()) {
                    val entry = entries.optJSONObject(i) ?: continue
                    if (entry.optString("type") != "file") continue
                    val path = entry.optString("path")
                    if (!path.endsWith(MODEL_EXTENSION)) continue
                    // LFS-backed files report their real size inside the "lfs" object.
                    val size = entry.optJSONObject("lfs")?.optLong("size") ?: entry.optLong("size")
                    add(HfModelFile(path, size))
                }
            }
            files.sortedBy { it.sizeBytes }
        } finally {
            connection.disconnect()
        }
    }

    /**
     * Downloads [file] from [repoId] into [targetDir], emitting [DownloadProgress]
     * events and finally [DownloadCompleted]. Writes to a `.part` temp file first
     * so an interrupted download never leaves a broken model behind.
     *
     * Resumable: a `.part` file left by a dropped connection is continued with an HTTP
     * Range request instead of starting over. The `.part` is kept on failure and on
     * coroutine cancellation (the caller decides whether a user "Cancel" discards it).
     */
    fun download(
        repoId: String,
        file: HfModelFile,
        targetDir: File,
        revision: String = HfRepoRef.DEFAULT_REVISION,
    ): Flow<Any> = flow {
        targetDir.mkdirs()
        val destination = File(targetDir, file.fileName)
        val partial = File(targetDir, file.fileName + PARTIAL_SUFFIX)
        val encodedPath = file.path.split('/').joinToString("/") { java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
        val url = "https://huggingface.co/$repoId/resolve/$revision/$encodedPath"

        var existing = if (partial.exists()) partial.length() else 0L
        // A .part larger than the real file can only be stale or corrupt.
        if (file.sizeBytes > 0 && existing > file.sizeBytes) {
            partial.delete()
            existing = 0
        }

        var connection: HttpURLConnection? = null
        try {
            if (file.sizeBytes <= 0 || existing < file.sizeBytes) {
                var conn = openFollowingRedirects(url, rangeStart = existing)
                connection = conn
                var code = conn.responseCode
                if (code == HTTP_RANGE_NOT_SATISFIABLE && existing > 0) {
                    // The server no longer agrees with our partial file: start clean.
                    conn.disconnect()
                    partial.delete()
                    existing = 0
                    conn = openFollowingRedirects(url, rangeStart = 0)
                    connection = conn
                    code = conn.responseCode
                }
                if (code != HttpURLConnection.HTTP_OK && code != HttpURLConnection.HTTP_PARTIAL) {
                    throw IOException(downloadHttpMessage(code))
                }
                // 200 means the server ignored Range and is sending the whole file again.
                val resuming = code == HttpURLConnection.HTTP_PARTIAL && existing > 0
                if (!resuming) existing = 0

                val buffer = ByteArray(BUFFER_SIZE_BYTES)
                var received = existing
                var lastReported = existing
                emit(DownloadProgress(file.fileName, received, file.sizeBytes))
                conn.inputStream.use { source ->
                    FileOutputStream(partial, resuming).use { sink ->
                        while (true) {
                            val read = source.read(buffer)
                            if (read == -1) break
                            sink.write(buffer, 0, read)
                            received += read
                            // Report rarely enough to keep recomposition cheap.
                            if (received - lastReported >= REPORT_INTERVAL_BYTES) {
                                lastReported = received
                                emit(DownloadProgress(file.fileName, received, file.sizeBytes))
                            }
                        }
                    }
                }
            }
            if (file.sizeBytes > 0 && partial.length() != file.sizeBytes) {
                throw IOException("The download stopped early (${partial.length()} of ${file.sizeBytes} bytes). Tap retry to continue.")
            }
            destination.delete()
            if (!partial.renameTo(destination)) {
                throw IOException("Could not finalize download of ${file.fileName}")
            }
            emit(DownloadCompleted(destination))
        } finally {
            connection?.disconnect()
        }
    }.flowOn(Dispatchers.IO)

    /**
     * Asks Hugging Face who the saved token belongs to.
     *
     * @return the account name.
     * @throws IOException with a readable message when the token is missing, rejected or unreachable.
     */
    suspend fun verifyToken(): String = withContext(Dispatchers.IO) {
        if (tokenProvider().isEmpty()) throw IOException("No token saved.")
        val connection = openConnection("https://huggingface.co/api/whoami-v2")
        try {
            when (val code = connection.responseCode) {
                HttpURLConnection.HTTP_OK ->
                    org.json.JSONObject(connection.inputStream.bufferedReader().readText()).optString("name")
                        .ifBlank { "your account" }
                401, 403 -> throw IOException("Hugging Face didn't accept this token.")
                else -> throw IOException("Couldn't check the token (HTTP $code).")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun openConnection(url: String): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = CONNECT_TIMEOUT_MS
        connection.readTimeout = READ_TIMEOUT_MS
        val token = tokenProvider()
        if (token.isNotEmpty()) {
            connection.setRequestProperty("Authorization", "Bearer $token")
        }
        return connection
    }

    /**
     * Opens [url] following redirects by hand. Model files redirect to a CDN with a pre-signed
     * URL; the Hugging Face token must not travel there (it can make the CDN reject the request),
     * so it is only sent to Hugging Face's own hosts. [rangeStart] > 0 asks to resume.
     */
    private fun openFollowingRedirects(url: String, rangeStart: Long): HttpURLConnection {
        var current = url
        repeat(MAX_REDIRECTS + 1) {
            val connection = URL(current).openConnection() as HttpURLConnection
            connection.instanceFollowRedirects = false
            connection.connectTimeout = CONNECT_TIMEOUT_MS
            connection.readTimeout = READ_TIMEOUT_MS
            connection.setRequestProperty("Accept-Encoding", "identity")
            val token = tokenProvider()
            if (token.isNotEmpty() && isHuggingFaceHost(connection.url.host)) {
                connection.setRequestProperty("Authorization", "Bearer $token")
            }
            if (rangeStart > 0) connection.setRequestProperty("Range", "bytes=$rangeStart-")
            val code = connection.responseCode
            if (code in REDIRECT_CODES) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank()) throw IOException("Hugging Face sent a broken redirect.")
                current = URL(URL(current), location).toString()
            } else {
                return connection
            }
        }
        throw IOException("Hugging Face redirected too many times.")
    }

    private companion object {
        const val MODEL_EXTENSION = ".litertlm"
        const val PARTIAL_SUFFIX = ".part"
        const val BUFFER_SIZE_BYTES = 64 * 1024
        const val REPORT_INTERVAL_BYTES = 8L * 1024 * 1024
        const val HTTP_RANGE_NOT_SATISFIABLE = 416
        const val MAX_REDIRECTS = 6
        val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
        const val CONNECT_TIMEOUT_MS = 15_000
        const val READ_TIMEOUT_MS = 30_000
    }
}

private fun isHuggingFaceHost(host: String?): Boolean {
    val h = host?.lowercase() ?: return false
    return h == "huggingface.co" || h == "www.huggingface.co" || h == "hf.co" || h == "www.hf.co"
}

private fun downloadHttpMessage(code: Int): String = when (code) {
    401, 403 -> "Hugging Face refused the download ($code). Check your token and that you accepted the model's license."
    404 -> "That file isn't in the repository any more."
    429 -> "Hugging Face is busy right now. Wait a minute and try again."
    in 500..599 -> "Hugging Face had a problem ($code). Try again in a few minutes."
    else -> "Download failed with HTTP $code"
}

/** True when the failure just means the phone can't reach the internet. */
fun isOfflineFailure(t: Throwable): Boolean {
    var cause: Throwable? = t
    while (cause != null) {
        if (cause is java.net.UnknownHostException || cause is java.net.ConnectException ||
            cause is java.net.NoRouteToHostException || cause is java.net.SocketException
        ) return true
        cause = cause.cause
    }
    return false
}

/** A message a non-technical person can act on, whatever went wrong. */
fun friendlyDownloadError(t: Throwable): String {
    if (isOfflineFailure(t)) return "You're offline. Connect to Wi-Fi or mobile data and try again."
    var cause: Throwable? = t
    while (cause != null) {
        if (cause is java.net.SocketTimeoutException) return "The connection is too slow or dropped. Try again; it picks up where it stopped."
        if (cause is javax.net.ssl.SSLException) return "Couldn't make a secure connection to Hugging Face. Check your connection and the phone's date and time."
        cause = cause.cause
    }
    val message = t.message.orEmpty()
    if (message.contains("ENOSPC", ignoreCase = true) || message.contains("No space left", ignoreCase = true)) {
        return "Your phone ran out of storage. Free some space and try again."
    }
    return message.ifBlank { "Something went wrong. Try again." }
}
