package com.mcplocal.app.sandbox

import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

/**
 * Runs the user-space `proot` runtime against a rootfs extracted into the
 * app's private storage — no root or system access required. Ported from
 * Kai 9000's `ProotLauncher.kt` (Apache-2.0), trimmed to what this app
 * needs: one-shot bootstrap commands (`execute`) and a long-running process
 * with open stdio (`start`) for a stdio MCP server. Kai's own version adds
 * PTY/terminal-session handling this app has no use for.
 *
 * The exact flags, binds, and environment variables below are load-bearing —
 * they're copied from a working reference implementation, not derived from
 * proot's general documentation, because proot-on-Android has enough sharp
 * edges (loader paths, bind mount ordering, `-0` for simulated root) that
 * "should work" isn't good enough here.
 */
class ProotLauncher(
    private val prootPath: String,
    private val libDir: String,
    private val rootfsPath: String,
    private val tmpPath: String,
) {

    /** Starts [command] (a full shell command string) and returns the live process — stdio stays open. */
    fun start(command: String, workingDir: String = "/root", extraEnv: Map<String, String> = emptyMap()): Process =
        Runtime.getRuntime().exec(buildArgs(command, workingDir), buildEnv(extraEnv), File(rootfsPath).parentFile)

    /**
     * Runs [command] to completion. stdout and stderr are drained concurrently —
     * reading them in sequence deadlocks as soon as the other pipe's buffer fills.
     */
    fun execute(
        command: String,
        timeoutSeconds: Long,
        workingDir: String = "/root",
        extraEnv: Map<String, String> = emptyMap(),
    ): ProotResult = try {
        val process = start(command, workingDir, extraEnv)
        val stdout = CompletableFuture.supplyAsync { process.inputStream.bufferedReader().readText() }
        val stderr = CompletableFuture.supplyAsync { process.errorStream.bufferedReader().readText() }
        if (process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
            ProotResult(success = process.exitValue() == 0, stdout = stdout.get(), stderr = stderr.get(), exitCode = process.exitValue())
        } else {
            process.destroyForcibly()
            ProotResult(success = false, timedOut = true, error = "Timed out after ${timeoutSeconds}s")
        }
    } catch (e: Exception) {
        ProotResult(success = false, error = e.message ?: "Failed to execute command in sandbox")
    }

    private fun buildArgs(command: String, workingDir: String): Array<String> = arrayOf(
        prootPath,
        "--rootfs=$rootfsPath",
        "--bind=/dev",
        "--bind=/proc",
        "--bind=/sys",
        "--bind=$tmpPath:/tmp",
        "-0",
        "-w",
        workingDir,
        "/bin/sh",
        "-c",
        command,
    )

    private fun buildEnv(extraEnv: Map<String, String>): Array<String> {
        val loaderPath = File(prootPath).parent.orEmpty() + "/libproot-loader.so"
        val base = mapOf(
            "HOME" to "/root",
            "PATH" to "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
            "TERM" to "xterm-256color",
            "LANG" to "C.UTF-8",
            "LD_LIBRARY_PATH" to libDir,
            "PROOT_TMP_DIR" to tmpPath,
            "PROOT_LOADER" to loaderPath,
        )
        // The proot plumbing variables win over the server's own `env`: an imported config
        // must not be able to repoint the loader or the library path.
        val protected = base.filterKeys { it == "LD_LIBRARY_PATH" || it.startsWith("PROOT_") }
        return (base + extraEnv + protected).map { (k, v) -> "$k=$v" }.toTypedArray()
    }
}

/** Outcome of a one-shot command inside the rootfs. */
data class ProotResult(
    val success: Boolean,
    val stdout: String = "",
    val stderr: String = "",
    val exitCode: Int = -1,
    val timedOut: Boolean = false,
    val error: String? = null,
) {
    /** Best available explanation for a failure — prefers stderr, falls back to stdout, then the exception message. */
    fun failureDetail(): String = stderr.ifBlank { stdout }.ifBlank { error.orEmpty() }.trim().ifBlank { "unknown error" }
}

/** Safely quotes [arg] for inclusion in a `/bin/sh -c` command string. */
fun shellQuote(arg: String): String = "'" + arg.replace("'", "'\\''") + "'"
