package com.mcplocal.app.data

import android.content.Context
import com.mcplocal.app.data.secure.EncryptedFileStore
import com.mcplocal.app.data.secure.SecretKeyProvider
import java.io.File
import javax.crypto.KeyGenerator
import kotlin.io.path.createTempDirectory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`

class MemoryRepositoryTest {

    private lateinit var dir: File
    private lateinit var context: Context
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
    private val keys = SecretKeyProvider { key }

    @Before
    fun setUp() {
        dir = createTempDirectory(prefix = "memory_repo_test").toFile()
        context = mock(Context::class.java)
        `when`(context.filesDir).thenReturn(dir)
    }

    private fun repo() = MemoryRepository(context, keys)

    @Test
    fun `add, dedupe and persist across instances`() {
        val r = repo()
        assertTrue(r.add("Likes tea", "preference"))
        assertFalse(r.add("  likes TEA ", "fact"))
        assertFalse(r.add("   ", "fact"))

        assertEquals(listOf("Likes tea"), repo().memories.value.map { it.content })
    }

    @Test
    fun `memories saved in the same millisecond still get distinct ids`() {
        val r = repo()
        repeat(50) { r.add("fact $it", "fact") }
        val ids = r.memories.value.map { it.createdAt }
        assertEquals(50, ids.toSet().size)
    }

    @Test
    fun `update changes text and category but keeps usage`() {
        val r = repo()
        r.add("Works at Acme", "fact")
        r.search("acme")
        val original = r.memories.value.single()

        assertTrue(r.update(original, "Works at Globex", "preference"))

        val updated = r.memories.value.single()
        assertEquals("Works at Globex", updated.content)
        assertEquals("preference", updated.category)
        assertEquals(1, updated.hitCount)
        assertEquals(original.createdAt, updated.createdAt)
    }

    @Test
    fun `update refuses blank text and duplicates`() {
        val r = repo()
        r.add("A", "fact")
        r.add("B", "fact")
        val a = r.memories.value.first { it.content == "A" }

        assertFalse(r.update(a, " ", "fact"))
        assertFalse(r.update(a, "b", "fact"))
    }

    @Test
    fun `restore puts a deleted memory back with its usage`() {
        val r = repo()
        r.add("Keep me", "fact")
        r.search("keep")
        val memory = r.memories.value.single()
        r.delete(memory.content)
        assertTrue(r.memories.value.isEmpty())

        assertTrue(r.restore(memory))

        assertEquals(memory, r.memories.value.single())
    }

    @Test
    fun `search only counts the memories it returns`() {
        val r = repo()
        repeat(3) { r.add("coffee note $it", "fact") }

        val found = r.search("coffee", limit = 2)

        assertEquals(2, found.size)
        assertEquals(2, r.memories.value.count { it.hitCount == 1 })
        assertEquals(1, r.memories.value.count { it.hitCount == 0 })
    }

    @Test
    fun `entries from an older file without ids or categories are repaired`() {
        EncryptedFileStore(dir, "memories.json", keys).write(
            """[{"content":"Old one"},{"content":"Old two","category":"fact","hitCount":3},{"content":null},null,{"content":"old ONE"}]""",
        )

        val loaded = repo().memories.value

        assertEquals(setOf("Old one", "Old two"), loaded.map { it.content }.toSet())
        assertEquals(loaded.size, loaded.map { it.createdAt }.toSet().size)
        assertTrue(loaded.all { it.createdAt > 0 && it.category.isNotEmpty() })
        assertEquals(3, loaded.first { it.content == "Old two" }.hitCount)
    }

    @Test
    fun `invalid JSON starts empty and keeps a copy of the file`() {
        EncryptedFileStore(dir, "memories.json", keys).write("not json at all")

        assertTrue(repo().memories.value.isEmpty())
        assertTrue(File(dir, "memories.json.enc.corrupt").exists())
    }

    @Test
    fun `export lists one memory per line`() {
        val r = repo()
        r.add("One", "fact")
        r.add("Two", "preference")

        assertEquals("- [preference] Two\n- [fact] One", r.exportText())
    }

    @Test
    fun `very long text is capped`() {
        val r = repo()
        r.add("x".repeat(5000), "fact")
        assertEquals(MemoryRepository.MAX_CONTENT_CHARS, r.memories.value.single().content.length)
    }
}
