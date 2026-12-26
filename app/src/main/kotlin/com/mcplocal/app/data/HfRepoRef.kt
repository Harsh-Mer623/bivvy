package com.mcplocal.app.data

/**
 * A Hugging Face repo the user pointed us at: [repoId] (`owner/name`), the
 * [revision] (branch or commit, `main` unless the link names one) and, when the
 * link was to one specific file, that file's [filePath] inside the repo.
 */
data class HfRepoRef(
    val repoId: String,
    val revision: String = DEFAULT_REVISION,
    val filePath: String? = null,
) {
    companion object {
        const val DEFAULT_REVISION = "main"
    }
}

private val SEGMENT = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,95}$")
private val REVISION = Regex("^[A-Za-z0-9][A-Za-z0-9._/-]{0,127}$")
private val HOSTS = setOf("huggingface.co", "www.huggingface.co", "hf.co")

/**
 * Understands everything a person might paste for "my model":
 * - `owner/name`
 * - `https://huggingface.co/owner/name`
 * - `https://huggingface.co/owner/name/tree/<revision>[/folder]`
 * - `https://huggingface.co/owner/name/blob/<revision>/path/model.litertlm`
 * - `https://huggingface.co/owner/name/resolve/<revision>/path/model.litertlm?download=true`
 * - the same with `hf.co`, a missing scheme, or `hf://owner/name`
 *
 * Returns null for anything else — in particular any other host, so a pasted
 * link can never make the app send the user's token to a site that isn't
 * Hugging Face. Only plain `owner/name` characters are accepted, so the result
 * is safe to splice into API and download URLs.
 */
fun parseHuggingFaceInput(input: String): HfRepoRef? {
    var text = input.trim().trim('"', '\'', '<', '>')
    if (text.isEmpty()) return null
    text = text.substringBefore('#').substringBefore('?')

    val path = when {
        text.startsWith("hf://", ignoreCase = true) -> text.substring(5)
        Regex("^[A-Za-z][A-Za-z0-9+.-]*://").containsMatchIn(text) -> {
            if (!text.startsWith("https://", ignoreCase = true)) return null
            val rest = text.substring(8)
            val host = rest.substringBefore('/').lowercase()
            if (host !in HOSTS) return null
            rest.substringAfter('/', missingDelimiterValue = "")
        }
        else -> {
            val first = text.substringBefore('/').lowercase()
            if (first in HOSTS) text.substringAfter('/', missingDelimiterValue = "") else text
        }
    }

    val parts = path.trim('/').split('/').filter { it.isNotEmpty() }
    if (parts.size < 2) return null
    val owner = parts[0]
    val name = parts[1]
    if (!SEGMENT.matches(owner) || !SEGMENT.matches(name)) return null

    var revision = HfRepoRef.DEFAULT_REVISION
    var filePath: String? = null
    if (parts.size >= 4 && parts[2] in setOf("tree", "blob", "resolve", "raw")) {
        revision = parts[3]
        if (!REVISION.matches(revision) || ".." in revision) return null
        val tail = parts.drop(4)
        if (tail.any { it == ".." || it == "." }) return null
        if (tail.isNotEmpty() && parts[2] != "tree") filePath = tail.joinToString("/")
    } else if (parts.size > 2) {
        // Unknown sub-page (e.g. /discussions): still a valid repo, ignore the rest.
    }
    return HfRepoRef("$owner/$name", revision, filePath?.takeIf { it.endsWith(".litertlm") })
}
