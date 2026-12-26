package com.mcplocal.app.ui.chat

/*
 * Small, forgiving Markdown parser for model replies. Pure Kotlin (no Compose) so it is unit-tested
 * (MarkdownParserTest). Half-typed constructs while a reply is still streaming degrade to plain
 * text and snap into place once closed; nothing here ever throws on odd input.
 */

internal enum class ColAlign { START, CENTER, END }

internal sealed interface MdBlock {
    data class Paragraph(val text: String) : MdBlock
    data class Heading(val level: Int, val text: String) : MdBlock
    data class ListItem(val marker: String, val text: String, val depth: Int = 0) : MdBlock
    data class Code(val code: String, val language: String? = null) : MdBlock
    data class Quote(val text: String) : MdBlock
    data class Table(val header: List<String>, val rows: List<List<String>>, val aligns: List<ColAlign>) : MdBlock
    data object Rule : MdBlock
}

private val RULE = Regex("^\\s{0,3}([-*_])(\\s*\\1){2,}\\s*$")
private val HEADING = Regex("^\\s{0,3}(#{1,6})\\s+(.*)$")
private val HEADING_TRAILING_HASHES = Regex("\\s+#+\\s*$")
private val QUOTE = Regex("^\\s{0,3}>\\s?(.*)$")
private val BULLET = Regex("^(\\s*)([-*+•])\\s+(.*)$")
private val NUMBERED = Regex("^(\\s*)(\\d{1,3})[.)]\\s+(.*)$")
private val TABLE_SEPARATOR = Regex("^\\s*\\|?\\s*:?-{1,}:?\\s*(\\|\\s*:?-{1,}:?\\s*)*\\|?\\s*$")
private val BULLET_MARKERS = listOf("•", "◦", "▪", "▪")

private fun indentDepth(indent: String): Int {
    var width = 0
    for (ch in indent) width += if (ch == '\t') 4 else 1
    return (width / 2).coerceIn(0, 3)
}

private fun splitTableRow(line: String): List<String> {
    var s = line.trim()
    if (s.startsWith("|")) s = s.substring(1)
    if (s.endsWith("|") && !s.endsWith("\\|")) s = s.dropLast(1)
    val cells = ArrayList<String>()
    val cur = StringBuilder()
    var i = 0
    while (i < s.length) {
        val c = s[i]
        if (c == '\\' && i + 1 < s.length && s[i + 1] == '|') { cur.append('|'); i += 2; continue }
        if (c == '|') { cells += cur.toString().trim(); cur.clear() } else cur.append(c)
        i++
    }
    cells += cur.toString().trim()
    return cells
}

private fun alignOf(cell: String): ColAlign {
    val c = cell.trim()
    return when {
        c.startsWith(":") && c.endsWith(":") && c.length > 1 -> ColAlign.CENTER
        c.endsWith(":") -> ColAlign.END
        else -> ColAlign.START
    }
}

internal fun parseBlocks(source: String): List<MdBlock> {
    val blocks = mutableListOf<MdBlock>()
    val paragraph = StringBuilder()
    fun flushParagraph() {
        if (paragraph.isNotEmpty()) {
            blocks += MdBlock.Paragraph(paragraph.toString().trim())
            paragraph.clear()
        }
    }

    val lines = source.replace("\r\n", "\n").replace('\r', '\n').split('\n')
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trimStart()

        // Fenced code. An unclosed fence (still streaming) renders what has arrived so far.
        if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
            flushParagraph()
            val fence = trimmed.take(3)
            val language = trimmed.drop(3).trim().takeWhile { !it.isWhitespace() }.ifEmpty { null }
            val code = StringBuilder()
            i++
            while (i < lines.size && !lines[i].trimStart().startsWith(fence)) {
                if (code.isNotEmpty()) code.append('\n')
                code.append(lines[i])
                i++
            }
            blocks += MdBlock.Code(code.toString(), language)
            i++
            continue
        }

        if (line.isBlank()) { flushParagraph(); i++; continue }

        if (RULE.matches(line)) { flushParagraph(); blocks += MdBlock.Rule; i++; continue }

        val heading = HEADING.matchEntire(line)
        if (heading != null) {
            flushParagraph()
            val text = heading.groupValues[2].replace(HEADING_TRAILING_HASHES, "").trim()
            blocks += MdBlock.Heading(heading.groupValues[1].length, text)
            i++
            continue
        }

        if (QUOTE.matches(line)) {
            flushParagraph()
            val quoted = StringBuilder()
            while (i < lines.size) {
                val q = QUOTE.matchEntire(lines[i]) ?: break
                if (quoted.isNotEmpty()) quoted.append('\n')
                quoted.append(q.groupValues[1])
                i++
            }
            blocks += MdBlock.Quote(quoted.toString().trim())
            continue
        }

        // Table: a header row, then a |---|---| separator, then body rows.
        if ('|' in line && i + 1 < lines.size && '|' in lines[i + 1] && TABLE_SEPARATOR.matches(lines[i + 1])) {
            flushParagraph()
            val header = splitTableRow(line)
            val aligns = splitTableRow(lines[i + 1]).map(::alignOf)
            i += 2
            val rows = mutableListOf<List<String>>()
            while (i < lines.size && lines[i].isNotBlank() && '|' in lines[i]) {
                val cells = splitTableRow(lines[i])
                rows += List(header.size) { col -> cells.getOrElse(col) { "" } }
                i++
            }
            blocks += MdBlock.Table(header, rows, List(header.size) { aligns.getOrElse(it) { ColAlign.START } })
            continue
        }

        val bullet = BULLET.matchEntire(line)
        val numbered = NUMBERED.matchEntire(line)
        when {
            bullet != null -> {
                flushParagraph()
                val depth = indentDepth(bullet.groupValues[1])
                var text = bullet.groupValues[3]
                var marker = BULLET_MARKERS[depth]
                when {
                    text.startsWith("[ ] ") || text == "[ ]" -> { marker = "☐"; text = text.drop(3).trim() }
                    text.startsWith("[x] ", ignoreCase = true) || text.equals("[x]", ignoreCase = true) -> { marker = "☑"; text = text.drop(3).trim() }
                }
                blocks += MdBlock.ListItem(marker, text, depth)
            }
            numbered != null -> {
                flushParagraph()
                blocks += MdBlock.ListItem("${numbered.groupValues[2]}.", numbered.groupValues[3], indentDepth(numbered.groupValues[1]))
            }
            // An indented follow-on line belongs to the list item above it.
            paragraph.isEmpty() && blocks.lastOrNull() is MdBlock.ListItem && line.length - trimmed.length >= 2 -> {
                val last = blocks.removeAt(blocks.lastIndex) as MdBlock.ListItem
                blocks += last.copy(text = last.text + "\n" + trimmed.trimEnd())
            }
            else -> {
                if (paragraph.isNotEmpty()) paragraph.append('\n')
                paragraph.append(line.trimEnd())
            }
        }
        i++
    }
    flushParagraph()
    return blocks
}

// ─── Inline ──────────────────────────────────────────────────────────────────

/** One run of inline text with a single style. [link] is non-null only for safe, tappable URLs. */
internal data class InlineRun(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val strike: Boolean = false,
    val code: Boolean = false,
    val link: String? = null,
)

private data class InlineStyle(
    val bold: Boolean = false,
    val italic: Boolean = false,
    val strike: Boolean = false,
    val link: String? = null,
)

private const val ESCAPABLE = "\\`*_{}[]()#+-.!|~<>"

/** Only plain web/mail/phone links are ever tappable: never intent:, javascript:, file:, content:… */
internal fun isSafeLinkUrl(url: String): Boolean {
    val u = url.trim()
    if (u.isEmpty() || u.length > 2048) return false
    if (u.any { it.isWhitespace() || it.isISOControl() || it == '\\' }) return false
    val lower = u.lowercase()
    return lower.startsWith("https://") || lower.startsWith("http://") ||
        lower.startsWith("mailto:") || lower.startsWith("tel:")
}

internal fun parseInline(source: String): List<InlineRun> {
    val out = ArrayList<InlineRun>()
    val normalized = source.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
    parseInto(normalized, InlineStyle(), out, depth = 0)
    // Merge neighbours with identical style so spans stay few.
    val merged = ArrayList<InlineRun>()
    for (run in out) {
        val last = merged.lastOrNull()
        if (last != null && !run.code && last.copy(text = "") == run.copy(text = "")) {
            merged[merged.lastIndex] = last.copy(text = last.text + run.text)
        } else {
            merged += run
        }
    }
    return merged
}

private fun parseInto(s: String, style: InlineStyle, out: MutableList<InlineRun>, depth: Int) {
    val sb = StringBuilder()
    fun flush() {
        if (sb.isNotEmpty()) {
            out += InlineRun(sb.toString(), style.bold, style.italic, style.strike, false, style.link)
            sb.clear()
        }
    }
    var i = 0
    while (i < s.length) {
        val c = s[i]
        when {
            c == '\\' && i + 1 < s.length && s[i + 1] in ESCAPABLE -> { sb.append(s[i + 1]); i += 2 }

            c == '`' -> {
                var n = 0
                while (i + n < s.length && s[i + n] == '`') n++
                val close = findBacktickRun(s, i + n, n)
                if (close >= 0) {
                    flush()
                    var inner = s.substring(i + n, close)
                    if (inner.length > 1 && inner.startsWith(' ') && inner.endsWith(' ') && inner.isNotBlank()) inner = inner.substring(1, inner.length - 1)
                    out += InlineRun(inner, style.bold, style.italic, style.strike, code = true, link = style.link)
                    i = close + n
                } else {
                    sb.append(s, i, i + n); i += n
                }
            }

            c == '[' && depth < 3 -> {
                val link = matchLink(s, i)
                if (link != null) {
                    flush()
                    val safe = if (isSafeLinkUrl(link.url)) link.url else null
                    parseInto(link.label, style.copy(link = safe ?: style.link), out, depth + 1)
                    i = link.end
                } else { sb.append(c); i++ }
            }

            (c == 'h' || c == 'H') && isUrlStart(s, i) -> {
                val end = urlEnd(s, i)
                val url = s.substring(i, end)
                if (isSafeLinkUrl(url) && url.length > "https://".length) {
                    flush()
                    out += InlineRun(url, style.bold, style.italic, style.strike, false, url)
                    i = end
                } else { sb.append(c); i++ }
            }

            c == '*' || c == '_' || c == '~' -> {
                val handled = tryEmphasis(s, i, c, style, out, ::flush, depth)
                if (handled > 0) i = handled else {
                    var n = 0
                    while (i + n < s.length && s[i + n] == c) n++
                    sb.append(s, i, i + n); i += n
                }
            }

            else -> { sb.append(c); i++ }
        }
    }
    flush()
}

/** Index of a backtick run of exactly [n] at or after [from], or -1. */
private fun findBacktickRun(s: String, from: Int, n: Int): Int {
    var i = from
    while (i < s.length) {
        if (s[i] == '`') {
            var run = 0
            while (i + run < s.length && s[i + run] == '`') run++
            if (run == n) return i
            i += run
        } else i++
    }
    return -1
}

private class LinkMatch(val label: String, val url: String, val end: Int)

private fun matchLink(s: String, start: Int): LinkMatch? {
    var depth = 0
    var i = start
    while (i < s.length) {
        when (s[i]) {
            '\\' -> i++
            '[' -> depth++
            ']' -> { depth--; if (depth == 0) break }
            '\n' -> if (s.getOrNull(i + 1) == '\n') return null
        }
        i++
    }
    if (i >= s.length || s.getOrNull(i + 1) != '(') return null
    val label = s.substring(start + 1, i)
    var j = i + 2
    var parens = 1
    while (j < s.length) {
        when (s[j]) {
            '(' -> parens++
            ')' -> { parens--; if (parens == 0) break }
            '\n' -> return null
        }
        j++
    }
    if (j >= s.length) return null
    var url = s.substring(i + 2, j).trim()
    // Drop an optional "title" after the URL, and <angle brackets>.
    val titleAt = url.indexOfFirst { it.isWhitespace() }
    if (titleAt > 0) url = url.substring(0, titleAt)
    url = url.removePrefix("<").removeSuffix(">")
    if (label.isEmpty()) return null
    return LinkMatch(label, url, j + 1)
}

private fun isUrlStart(s: String, i: Int): Boolean {
    if (i > 0 && s[i - 1].isLetterOrDigit()) return false
    return s.startsWith("https://", i, ignoreCase = true) || s.startsWith("http://", i, ignoreCase = true)
}

private fun urlEnd(s: String, start: Int): Int {
    var e = start
    while (e < s.length && !s[e].isWhitespace() && s[e] != '<' && s[e] != '>') e++
    // Trailing sentence punctuation isn't part of the link; a ")" is only if it was opened inside it.
    while (e > start) {
        val ch = s[e - 1]
        val opens = s.substring(start, e).count { it == '(' }
        val closes = s.substring(start, e).count { it == ')' }
        if (ch in ".,;:!?'\"]}" || (ch == ')' && closes > opens)) e-- else break
    }
    return e
}

/**
 * Tries to read an emphasis span opening at [i]. Returns the index after the span (and emits
 * its runs), or -1 when the marker is literal text.
 */
private fun tryEmphasis(
    s: String,
    i: Int,
    d: Char,
    style: InlineStyle,
    out: MutableList<InlineRun>,
    flush: () -> Unit,
    depth: Int,
): Int {
    var run = 0
    while (i + run < s.length && s[i + run] == d) run++
    val maxK = if (d == '~') 2 else 3
    if (d == '~' && run < 2) return -1
    val prev = if (i > 0) s[i - 1] else ' '
    var k = minOf(run, maxK)
    while (k >= 1) {
        if (d == '~' && k != 2) { k--; continue }
        val afterOpen = s.getOrNull(i + k)
        val validOpen = afterOpen != null && !afterOpen.isWhitespace() &&
            // intraword openers stay literal for 1-char markers: snake_case, 5*3
            !(k == 1 && prev.isLetterOrDigit()) &&
            !(d == '_' && prev.isLetterOrDigit())
        if (validOpen) {
            val close = findEmphasisClose(s, i + k, d, k)
            if (close > i + k) {
                val inner = s.substring(i + k, close)
                if (inner.isNotBlank()) {
                    flush()
                    val nextStyle = when (d) {
                        '~' -> style.copy(strike = true)
                        else -> when (k) {
                            1 -> style.copy(italic = true)
                            2 -> style.copy(bold = true)
                            else -> style.copy(bold = true, italic = true)
                        }
                    }
                    // Extra markers beyond k (e.g. "****") stay literal before the span.
                    parseInto(inner, nextStyle, out, depth + 1)
                    return close + k
                }
            }
        }
        k--
    }
    return -1
}

private fun findEmphasisClose(s: String, from: Int, d: Char, k: Int): Int {
    var j = from
    while (j < s.length) {
        val c = s[j]
        if (c == '`') { // markers inside inline code don't count
            var n = 0
            while (j + n < s.length && s[j + n] == '`') n++
            val end = findBacktickRun(s, j + n, n)
            j = if (end >= 0) end + n else j + n
            continue
        }
        if (c == '\\') { j += 2; continue }
        if (c == d) {
            var run = 0
            while (j + run < s.length && s[j + run] == d) run++
            val before = s[j - 1]
            val after = s.getOrNull(j + run)
            val flankOk = !before.isWhitespace() && !(d == '_' && after != null && after.isLetterOrDigit())
            if (flankOk && run >= k && (k >= 2 || run == 1 || d == '~')) {
                // Use the last k markers of the run so "**bold***" style leftovers don't break.
                return j + run - k
            }
            j += run
            continue
        }
        j++
    }
    return -1
}
