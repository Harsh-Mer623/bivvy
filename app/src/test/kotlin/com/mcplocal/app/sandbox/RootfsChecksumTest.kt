package com.mcplocal.app.sandbox

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class RootfsChecksumTest {

    private val hash = "3fbc6285032ed46821b511292633d7b2a6306a2e254f590e92bdafff56cf2f70"

    @Test
    fun `sha256sum output is parsed to the bare hash`() {
        assertEquals(hash, RootfsDownloader.parseSha256("$hash  alpine-minirootfs-3.22.5-aarch64.tar.gz\n"))
        assertEquals(hash, RootfsDownloader.parseSha256(hash.uppercase()))
    }

    @Test
    fun `garbage is rejected rather than compared`() {
        assertThrows(IOException::class.java) { RootfsDownloader.parseSha256("<html>404</html>") }
        assertThrows(IOException::class.java) { RootfsDownloader.parseSha256("") }
    }

    @Test
    fun `server env cannot override proot plumbing variables`() {
        val launcher = ProotLauncher("/lib/libproot.so", "/lib", "/data/rootfs", "/data/tmp")
        val env = launcher.javaClass.getDeclaredMethod("buildEnv", Map::class.java).apply { isAccessible = true }
            .invoke(launcher, mapOf("LD_LIBRARY_PATH" to "/evil", "PROOT_LOADER" to "/evil", "FOO" to "bar", "HOME" to "/x"))
            as Array<*>
        assertTrue(env.contains("LD_LIBRARY_PATH=/lib"))
        assertTrue(env.any { it.toString().startsWith("PROOT_LOADER=") && it.toString().endsWith("libproot-loader.so") })
        assertTrue(env.contains("FOO=bar"))
        assertTrue(env.contains("HOME=/x"))
    }
}
