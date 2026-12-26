package com.mcplocal.app.data.secure

import java.io.File
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import kotlin.io.path.createTempDirectory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class EncryptedFileStoreTest {

    private lateinit var dir: File
    private val key: SecretKey = newKey()
    private val keyProvider = SecretKeyProvider { key }

    @Before
    fun setUp() {
        dir = createTempDirectory(prefix = "encrypted_store_test").toFile()
    }

    @Test
    fun `text round-trips and is not stored as plain text`() {
        val store = EncryptedFileStore(dir, "memories.json", keyProvider)
        store.write("""[{"content":"My cat is called Miso"}]""")

        assertEquals("""[{"content":"My cat is called Miso"}]""", store.read())
        val onDisk = File(dir, "memories.json.enc").readBytes().toString(Charsets.ISO_8859_1)
        assertFalse(onDisk.contains("Miso"))
        assertFalse(File(dir, "memories.json").exists())
    }

    @Test
    fun `nothing stored reads as null`() {
        assertNull(EncryptedFileStore(dir, "memories.json", keyProvider).read())
    }

    @Test
    fun `legacy plain file is migrated and then deleted`() {
        File(dir, "memories.json").writeText("""["legacy"]""")
        File(dir, "memories.json.part").writeText("stale")

        val first = EncryptedFileStore(dir, "memories.json", keyProvider).read()

        assertEquals("""["legacy"]""", first)
        assertFalse(File(dir, "memories.json").exists())
        assertFalse(File(dir, "memories.json.part").exists())
        assertTrue(File(dir, "memories.json.enc").exists())
        assertEquals("""["legacy"]""", EncryptedFileStore(dir, "memories.json", keyProvider).read())
    }

    @Test
    fun `failed migration keeps the plain original`() {
        File(dir, "memories.json").writeText("""["legacy"]""")
        val brokenKey = SecretKeyProvider { error("Keystore unavailable") }

        val read = EncryptedFileStore(dir, "memories.json", brokenKey).read()

        assertEquals("""["legacy"]""", read)
        assertTrue(File(dir, "memories.json").exists())
        assertFalse(File(dir, "memories.json.enc").exists())
    }

    @Test
    fun `undecryptable file is moved aside instead of deleted`() {
        EncryptedFileStore(dir, "memories.json", keyProvider).write("secret")
        val otherKey = newKey()

        val read = EncryptedFileStore(dir, "memories.json", SecretKeyProvider { otherKey }).read()

        assertNull(read)
        assertFalse(File(dir, "memories.json.enc").exists())
        assertTrue(File(dir, "memories.json.enc.unreadable").exists())
    }

    @Test
    fun `a file copied over another store's file does not decrypt`() {
        EncryptedFileStore(dir, "memories.json", keyProvider).write("memories")
        File(dir, "memories.json.enc").copyTo(File(dir, "mcp_servers.json.enc"))

        assertNull(EncryptedFileStore(dir, "mcp_servers.json", keyProvider).read())
    }

    @Test
    fun `each write uses a fresh IV`() {
        val store = EncryptedFileStore(dir, "memories.json", keyProvider)
        store.write("same text")
        val first = File(dir, "memories.json.enc").readBytes()
        store.write("same text")
        val second = File(dir, "memories.json.enc").readBytes()

        assertFalse(first.contentEquals(second))
    }

    private fun newKey(): SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    @Test
    fun `undecryptable file is moved aside and reported for a user notice`() {
        EncryptedFileStore(dir, "notice.json", keyProvider).write("secret")
        SecureStoreNotices.acknowledge()
        val otherKey = SecretKeyProvider { newKey() }

        assertNull(EncryptedFileStore(dir, "notice.json", otherKey).read())

        assertTrue(File(dir, "notice.json.enc.unreadable").exists())
        assertTrue("notice.json" in SecureStoreNotices.resetStores.value)
        SecureStoreNotices.acknowledge()
        assertTrue(SecureStoreNotices.resetStores.value.isEmpty())
    }
}
