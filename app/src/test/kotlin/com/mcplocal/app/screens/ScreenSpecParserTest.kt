package com.mcplocal.app.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenSpecParserTest {

    @Test
    fun `parses a well-formed spec with every component type`() {
        val json = """
            {"title":"Quiz","components":[
                {"type":"card","title":"Q1","body":"What is 2+2?"},
                {"type":"stat","label":"Score","value":"0/1"},
                {"type":"list","items":["a","b"]},
                {"type":"choice","prompt":"Pick one","buttons":["3","4"]}
            ]}
        """.trimIndent()

        val screen = ScreenSpecParser.parse(json)

        assertEquals("Quiz", screen?.title)
        assertEquals(4, screen?.components?.size)
        assertTrue(screen?.components?.get(0) is ScreenComponent.Card)
        assertTrue(screen?.components?.get(3) is ScreenComponent.Choice)
    }

    @Test
    fun `truncated JSON returns null instead of throwing`() {
        assertNull(ScreenSpecParser.parse("""{"title":"Broken","components":[{"type":"card","title":"""))
    }

    @Test
    fun `unknown component type returns null instead of throwing`() {
        assertNull(ScreenSpecParser.parse("""{"title":"X","components":[{"type":"chart","data":[1,2,3]}]}"""))
    }

    @Test
    fun `a structurally wrong field (object where an array is expected) returns null`() {
        // Note: a primitive/primitive mismatch like a bare number for a String
        // field (e.g. "title":123) is NOT a case this covers — kotlinx.serialization
        // coerces JSON primitives into String fields regardless of the parser's
        // isLenient setting (verified empirically: title=123 decodes to title="123").
        // A structural mismatch (object/array shape vs. what's expected) is the
        // case that genuinely can't be coerced and must fail to decode.
        assertNull(ScreenSpecParser.parse("""{"title":"X","components":"not-an-array"}"""))
    }

    @Test
    fun `empty string returns null`() {
        assertNull(ScreenSpecParser.parse(""))
    }

    @Test
    fun `a spec with no components is still valid`() {
        val screen = ScreenSpecParser.parse("""{"title":"Empty"}""")
        assertEquals("Empty", screen?.title)
        assertEquals(emptyList<ScreenComponent>(), screen?.components)
    }
}
