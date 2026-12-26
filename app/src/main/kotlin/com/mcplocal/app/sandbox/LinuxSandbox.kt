package com.mcplocal.app.sandbox

import android.content.Context
import android.os.Build
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.cancellation.CancellationException

/** Where a [LinuxSandbox.ensureReady] call currently stands. */
sealed interface SandboxProgress {
    data object CheckingUnsupportedDevice : SandboxProgress
    data class Downloading(val receivedBytes: Long, val totalBytes: Long) : SandboxProgress
    data object Extracting : SandboxProgress
    data object InstallingBasePackages : SandboxProgress
    data object Ready : SandboxProgress
    data class Failed(val message: String) : SandboxProgress
}

/**
 * A minimal, single-purpose Linux sandbox: proot + a pinned Alpine Linux
 * rootfs, extracted once into app-private storage, with just enough set up
 * (DNS, package mirror, Node.js) to run one thing — a local stdio MCP
 * server via `npx`. Not a general-purpose terminal/file-browser sandbox
 * (that's Kai 9000's much larger feature); this exists to make
 * `{"command": "npx", "args": [...], "env": {...}}` server configs work.
 *
 * Alpine is pinned to v3.22 deliberately: newer `apk-tools` releases are
 * known-incompatible with proot (confirmed against Kai 9000's own
 * documented experience, not discovered independently — see the design
 * notes for this feature).
 */
class LinuxSandbox(private val context: Context) {

    private val sandboxDir = File(context.filesDir, "sandbox")
    private val rootfsDir = File(sandboxDir, "rootfs")
    private val tmpDir = File(sandboxDir, "tmp")
    private val readyMarker = File(sandboxDir, ".ready")

    /**
     * proot's DT_NEEDED entry is the versioned SONAME `libtalloc.so.2`, but
     * AGP's native-lib packaging only extracts files matching `lib*.so` —
     * anything else (including a real `.so.2` file) is silently dropped from
     * the APK. The vendored binary ships as `libtalloc.so` to survive
     * packaging; this symlink gives the dynamic linker the exact name it's
     * looking for without needing a second, differently-linked proot build.
     */
    private val libShimDir = File(sandboxDir, "libshim")

    val isReady: Boolean get() = readyMarker.exists()

    /**
     * One bootstrap at a time. Two stdio servers connecting together would otherwise both see
     * "not ready" and both run the download/extract, the second one deleting the rootfs the
     * first was still unpacking.
     */
    private val bootstrapLock = Mutex()

    /** True on the three ABIs this app ships proot binaries for. */
    fun isSupportedDevice(): Boolean = alpineArchFor(primaryAbi()) != null

    /**
     * Downloads, extracts, and provisions the sandbox if it isn't already —
     * a no-op emitting [SandboxProgress.Ready] immediately if [isReady].
     * Safe to call every time a stdio server needs to connect.
     */
    fun ensureReady(): Flow<SandboxProgress> = flow {
        if (isReady) {
            emit(SandboxProgress.Ready)
            return@flow
        }
        bootstrapLock.withLock {
        // Another caller may have finished the bootstrap while this one waited.
        if (isReady) {
            emit(SandboxProgress.Ready)
            return@flow
        }
        emit(SandboxProgress.CheckingUnsupportedDevice)
        val arch = alpineArchFor(primaryAbi())
            ?: run {
                emit(SandboxProgress.Failed("This device's CPU (${primaryAbi()}) isn't one of the three the sandbox supports."))
                return@flow
            }

        val tarball = File(sandboxDir, "alpine-minirootfs.tar.gz")
        try {
            RootfsDownloader.download(alpineDownloadUrl(arch), tarball) { received, total ->
                emit(SandboxProgress.Downloading(received, total))
            }

            emit(SandboxProgress.Extracting)
            rootfsDir.deleteRecursively()
            TarGzExtractor.extract(tarball, rootfsDir)
            tarball.delete()
            tmpDir.mkdirs()
            seedNetworking()
            pinRepositories()

            emit(SandboxProgress.InstallingBasePackages)
            val install = launcher().execute("apk update && apk add --no-cache nodejs npm", timeoutSeconds = BOOTSTRAP_TIMEOUT_SECONDS)
            if (!install.success) {
                rootfsDir.deleteRecursively() // leave no half-provisioned rootfs behind
                emit(SandboxProgress.Failed("Couldn't install Node.js in the sandbox: ${install.failureDetail()}"))
                return@flow
            }

            readyMarker.writeText(System.currentTimeMillis().toString())
            emit(SandboxProgress.Ready)
        } catch (e: CancellationException) {
            tarball.delete()
            throw e
        } catch (t: Throwable) {
            tarball.delete()
            emit(SandboxProgress.Failed(t.message ?: t.javaClass.simpleName))
        }
        }
    }.flowOn(Dispatchers.IO)

    fun launcher(): ProotLauncher {
        val libDir = context.applicationInfo.nativeLibraryDir
        ensureLibShim(libDir)
        return ProotLauncher(
            prootPath = "$libDir/libproot.so",
            libDir = "${libShimDir.path}:$libDir",
            rootfsPath = rootfsDir.path,
            tmpPath = tmpDir.path,
        )
    }

    /**
     * Creates the `libtalloc.so.2` symlink described on [libShimDir], self-healing
     * on every call rather than only once: Android's `nativeLibraryDir` can get a
     * new randomized path on a reinstall even without a version bump, which would
     * leave a stale symlink pointing at a now-nonexistent target. A dangling
     * symlink makes `File.exists()` return false while the link path itself is
     * still occupied, so `createSymbolicLink` would throw `FileAlreadyExistsException`
     * without the explicit delete below.
     */
    private fun ensureLibShim(libDir: String) {
        val shimTarget = File(libShimDir, "libtalloc.so.2")
        val realTarget = File(libDir, "libtalloc.so")
        if (shimTarget.exists() && java.nio.file.Files.readSymbolicLink(shimTarget.toPath()).toFile() == realTarget) return
        libShimDir.mkdirs()
        java.nio.file.Files.deleteIfExists(shimTarget.toPath())
        java.nio.file.Files.createSymbolicLink(shimTarget.toPath(), realTarget.toPath())
    }

    /**
     * Builds the shell command to launch [command] [args] as a long-running
     * stdio process — `exec` replaces the shell process itself, so the
     * spawned [Process]'s stdin/stdout are a direct pipe to [command], not
     * routed through an intermediary shell that would otherwise sit between
     * this app and the actual MCP server.
     */
    fun buildCommand(command: String, args: List<String>): String =
        (listOf("exec", command) + args).joinToString(" ") { shellQuote(it) }

    private fun seedNetworking() {
        // proot binds /dev, /proc, /sys from the host but not network config —
        // without this, DNS resolution inside the sandbox fails outright.
        File(rootfsDir, "etc/resolv.conf").writeText("nameserver 8.8.8.8\nnameserver 8.8.4.4\n")
    }

    private fun pinRepositories() {
        File(rootfsDir, "etc/apk/repositories").writeText(
            "https://dl-cdn.alpinelinux.org/alpine/v$ALPINE_VERSION/main\n" +
                "https://dl-cdn.alpinelinux.org/alpine/v$ALPINE_VERSION/community\n",
        )
    }

    private fun primaryAbi(): String = Build.SUPPORTED_ABIS.firstOrNull().orEmpty()

    private fun alpineArchFor(abi: String): String? = when (abi) {
        "arm64-v8a" -> "aarch64"
        "armeabi-v7a" -> "armv7"
        "x86_64" -> "x86_64"
        else -> null
    }

    private fun alpineDownloadUrl(arch: String): String =
        "https://dl-cdn.alpinelinux.org/alpine/v$ALPINE_VERSION/releases/$arch/" +
            "alpine-minirootfs-$ALPINE_PATCH_VERSION-$arch.tar.gz"

    private companion object {
        // Pinned, not "latest" — see the class doc. Verified to exist at time of
        // writing (dl-cdn.alpinelinux.org/alpine/v3.22/releases/<arch>/).
        const val ALPINE_VERSION = "3.22"
        const val ALPINE_PATCH_VERSION = "3.22.5"
        const val BOOTSTRAP_TIMEOUT_SECONDS = 180L
    }
}
