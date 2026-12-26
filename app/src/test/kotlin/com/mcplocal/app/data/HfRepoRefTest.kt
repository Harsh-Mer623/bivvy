package com.mcplocal.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HfRepoRefTest {

    @Test fun `plain owner slash name`() =
        assertEquals(HfRepoRef("litert-community/gemma-3-270m-it"), parseHuggingFaceInput("litert-community/gemma-3-270m-it"))

    @Test fun `repo page link`() =
        assertEquals(HfRepoRef("me/my-finetune"), parseHuggingFaceInput("https://huggingface.co/me/my-finetune"))

    @Test fun `scheme-less and hf co hosts`() {
        assertEquals(HfRepoRef("me/m"), parseHuggingFaceInput("huggingface.co/me/m"))
        assertEquals(HfRepoRef("me/m"), parseHuggingFaceInput("hf.co/me/m/"))
        assertEquals(HfRepoRef("me/m"), parseHuggingFaceInput("hf://me/m"))
    }

    @Test fun `surrounding whitespace, quotes and query strings are ignored`() =
        assertEquals(HfRepoRef("me/m"), parseHuggingFaceInput("  \"https://huggingface.co/me/m?library=litert\"  "))

    @Test fun `file link keeps revision and path`() {
        val ref = parseHuggingFaceInput("https://huggingface.co/me/m/resolve/v2/sub/dir/model-gpu.litertlm?download=true")
        assertEquals(HfRepoRef("me/m", "v2", "sub/dir/model-gpu.litertlm"), ref)
        assertEquals(
            HfRepoRef("me/m", "main", "a.litertlm"),
            parseHuggingFaceInput("https://huggingface.co/me/m/blob/main/a.litertlm"),
        )
    }

    @Test fun `tree link keeps the revision but names no file`() =
        assertEquals(HfRepoRef("me/m", "dev", null), parseHuggingFaceInput("https://huggingface.co/me/m/tree/dev"))

    @Test fun `a non-litertlm file link falls back to the whole repo`() =
        assertNull(parseHuggingFaceInput("https://huggingface.co/me/m/blob/main/README.md")?.filePath)

    @Test fun `other hosts are rejected so the token never leaves Hugging Face`() {
        assertNull(parseHuggingFaceInput("https://evil.example.com/me/m"))
        assertNull(parseHuggingFaceInput("https://huggingface.co.evil.com/me/m"))
        assertNull(parseHuggingFaceInput("http://huggingface.co/me/m"))
        assertNull(parseHuggingFaceInput("ftp://huggingface.co/me/m"))
        assertNull(parseHuggingFaceInput("https://user@evil.com/me/m"))
    }

    @Test fun `garbage and traversal are rejected`() {
        assertNull(parseHuggingFaceInput(""))
        assertNull(parseHuggingFaceInput("justonepart"))
        assertNull(parseHuggingFaceInput("me/../etc"))
        assertNull(parseHuggingFaceInput("me/m n"))
        assertNull(parseHuggingFaceInput("https://huggingface.co/me/m/resolve/../x/a.litertlm"))
        assertNull(parseHuggingFaceInput("https://huggingface.co/me/m/resolve/main/../../a.litertlm"))
    }
}
