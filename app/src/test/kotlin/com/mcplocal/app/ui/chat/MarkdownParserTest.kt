package com.mcplocal.app.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownParserTest {

    @Test
    fun `horizontal rules in every spelling become rules, not literal text`() {
        for (rule in listOf("---", "***", "___", "- - -", "* * *", "-----")) {
            assertEquals("rule '$rule'", listOf(MdBlock.Rule), parseBlocks(rule))
        }
    }

    @Test
    fun `a rule separates paragraphs and bold at line start is not a rule`() {
        val blocks = parseBlocks("Above\n\n---\n\nBelow\n\n**Bold** start")
        assertEquals(
            listOf(MdBlock.Paragraph("Above"), MdBlock.Rule, MdBlock.Paragraph("Below"), MdBlock.Paragraph("**Bold** start")),
            blocks,
        )
    }

    @Test
    fun `headings strip markers and trailing hashes`() {
        assertEquals(listOf(MdBlock.Heading(2, "Title")), parseBlocks("## Title ##"))
        assertEquals(listOf(MdBlock.Paragraph("#hashtag")), parseBlocks("#hashtag"))
    }

    @Test
    fun `nested lists keep depth and numbering`() {
        val blocks = parseBlocks("1. First\n   - nested a\n   - nested b\n2. Second")
        assertEquals(
            listOf(
                MdBlock.ListItem("1.", "First", 0),
                MdBlock.ListItem("◦", "nested a", 1),
                MdBlock.ListItem("◦", "nested b", 1),
                MdBlock.ListItem("2.", "Second", 0),
            ),
            blocks,
        )
    }

    @Test
    fun `task list items get check markers and wrapped lines join their item`() {
        val blocks = parseBlocks("- [ ] todo\n- [x] done\n- long item\n  continues here")
        assertEquals(MdBlock.ListItem("☐", "todo", 0), blocks[0])
        assertEquals(MdBlock.ListItem("☑", "done", 0), blocks[1])
        assertEquals(MdBlock.ListItem("•", "long item\ncontinues here", 0), blocks[2])
    }

    @Test
    fun `blockquote lines merge into one quote`() {
        assertEquals(listOf(MdBlock.Quote("one\ntwo")), parseBlocks("> one\n> two"))
    }

    @Test
    fun `table parses header, alignment and rows, padding short rows`() {
        val blocks = parseBlocks("| Name | Qty |\n|:--|--:|\n| Apple | 3 |\n| Pear |")
        val table = blocks.single() as MdBlock.Table
        assertEquals(listOf("Name", "Qty"), table.header)
        assertEquals(listOf(ColAlign.START, ColAlign.END), table.aligns)
        assertEquals(listOf(listOf("Apple", "3"), listOf("Pear", "")), table.rows)
    }

    @Test
    fun `a pipe in plain text is not a table`() {
        assertEquals(listOf(MdBlock.Paragraph("a | b")), parseBlocks("a | b"))
    }

    @Test
    fun `fenced code keeps language and survives being unclosed while streaming`() {
        assertEquals(listOf(MdBlock.Code("val x = 1", "kotlin")), parseBlocks("```kotlin\nval x = 1\n```"))
        assertEquals(listOf(MdBlock.Code("partial", null)), parseBlocks("```\npartial"))
    }

    @Test
    fun `inline bold italic code and strike`() {
        val runs = parseInline("a **b** *c* `d` ~~e~~ ***f***")
        assertEquals(
            listOf(
                InlineRun("a "),
                InlineRun("b", bold = true),
                InlineRun(" "),
                InlineRun("c", italic = true),
                InlineRun(" "),
                InlineRun("d", code = true),
                InlineRun(" "),
                InlineRun("e", strike = true),
                InlineRun(" "),
                InlineRun("f", bold = true, italic = true),
            ),
            runs,
        )
    }

    @Test
    fun `bold may contain italic and unclosed markers stay literal`() {
        assertEquals(
            listOf(InlineRun("x ", bold = true), InlineRun("y", bold = true, italic = true), InlineRun(" z", bold = true)),
            parseInline("**x *y* z**"),
        )
        assertEquals(listOf(InlineRun("**still typing")), parseInline("**still typing"))
        assertEquals(listOf(InlineRun("2 * 3 * 4 and snake_case_name")), parseInline("2 * 3 * 4 and snake_case_name"))
    }

    @Test
    fun `markdown links become safe tappable runs`() {
        val runs = parseInline("see [docs](https://example.com/a) now")
        assertEquals(InlineRun("docs", link = "https://example.com/a"), runs[1])
    }

    @Test
    fun `dangerous link schemes are shown as plain text`() {
        val runs = parseInline("[click](javascript:alert(1)) and [file](file:///etc/passwd)")
        assertTrue(runs.all { it.link == null })
        assertEquals("click and file", runs.joinToString("") { it.text }.replace(" and ", " and "))
    }

    @Test
    fun `bare urls link but trailing punctuation does not`() {
        val runs = parseInline("Visit https://example.com/page. Then (https://a.org/x)!")
        val links = runs.mapNotNull { it.link }
        assertEquals(listOf("https://example.com/page", "https://a.org/x"), links)
    }

    @Test
    fun `escapes and br tags`() {
        assertEquals(listOf(InlineRun("*not italic*")), parseInline("\\*not italic\\*"))
        assertEquals(listOf(InlineRun("a\nb")), parseInline("a<br>b"))
    }

    @Test
    fun `link safety allow-list`() {
        assertTrue(isSafeLinkUrl("https://example.com"))
        assertTrue(isSafeLinkUrl("mailto:a@b.co"))
        assertTrue(isSafeLinkUrl("tel:+123"))
        assertFalse(isSafeLinkUrl("intent://scan/#Intent;scheme=zxing;end"))
        assertFalse(isSafeLinkUrl("javascript:alert(1)"))
        assertFalse(isSafeLinkUrl("https://exa mple.com"))
        assertFalse(isSafeLinkUrl(""))
        assertNull(parseInline("[x](intent://y)").single().link)
    }

    @Test
    fun `never throws on odd input`() {
        for (s in listOf("", "[", "[]()", "**", "`", "```", "|", "|\n|-|", "> ", "- ", "1.", "[a](", "~~", "_", "***", "\u0000")) {
            parseBlocks(s)
            parseInline(s)
        }
    }
}
