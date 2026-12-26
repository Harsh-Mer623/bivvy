package com.mcplocal.app.tools

import com.google.gson.JsonParser
import com.mcplocal.app.mcp.McpToolRef
import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McpToolBudgetTest {

    private fun ref(server: String, name: String) = McpToolRef(
        qualifiedName = "${server}__$name", description = "d", inputSchema = ToolSchema(), serverName = server, toolName = name,
    )

    @Test fun `long descriptions shrink to the first sentence or a capped line`() {
        val text = "Get the forecast. " + "More detail ".repeat(200)
        assertEquals("Get the forecast.", McpToolBudget.compactDescription(text))
        val noSentence = "word ".repeat(200)
        assertTrue(McpToolBudget.compactDescription(noSentence).length <= 160)
    }

    @Test fun `schema keeps required first, caps properties, strips metadata`() {
        val props = (1..30).joinToString(",") { """"p$it":{"type":"string","description":"${"x".repeat(300)}","default":"zz","examples":["a"]}""" }
        val schema = JsonParser.parseString(
            """{"${'$'}schema":"http://json-schema.org/draft-07/schema#","type":"object","additionalProperties":false,
               "required":["p30"],"properties":{$props}}""",
        ).asJsonObject
        val compact = McpToolBudget.compactSchema(schema)
        val kept = compact.getAsJsonObject("properties")
        assertEquals(12, kept.size())
        assertTrue(kept.has("p30")) // required survives the cap
        assertFalse(compact.has("additionalProperties"))
        assertFalse(compact.has("${'$'}schema"))
        assertFalse(kept.getAsJsonObject("p1").has("default"))
        assertTrue(kept.getAsJsonObject("p1").get("description").asString.length <= 60)
        assertEquals("p30", compact.getAsJsonArray("required").single().asString)
    }

    @Test fun `enum values are capped and nested schemas shrink`() {
        val schema = JsonParser.parseString(
            """{"type":"object","properties":{"unit":{"type":"string","enum":[1,2,3,4,5,6,7,8,9,10,11,12]},
               "list":{"type":"array","items":{"type":"object","properties":{"a":{"type":"number"}}}}}}""",
        ).asJsonObject
        val compact = McpToolBudget.compactSchema(schema).getAsJsonObject("properties")
        assertEquals(8, compact.getAsJsonObject("unit").getAsJsonArray("enum").size())
        assertTrue(compact.getAsJsonObject("list").getAsJsonObject("items").getAsJsonObject("properties").has("a"))
    }

    @Test fun `selection fits the budget and shares it across servers`() {
        val refs = listOf(ref("big", "a"), ref("big", "b"), ref("big", "c"), ref("small", "x"))
        val sel = McpToolBudget.select(refs, budgetChars = 250) { 100 }
        assertEquals(2, sel.chosen.size)
        assertTrue(sel.chosen.any { it.serverName == "small" }) // the small server isn't starved
        assertEquals(2, sel.skipped.size)
        assertEquals(listOf("big__a", "small__x"), sel.chosen.map { it.qualifiedName }) // original order
    }

    @Test fun `everything fits when the budget is large`() {
        val refs = (1..5).map { ref("s", "t$it") }
        assertEquals(5, McpToolBudget.select(refs, 10_000) { 100 }.chosen.size)
        assertTrue(McpToolBudget.select(refs, 10_000) { 100 }.skipped.isEmpty())
    }
}
