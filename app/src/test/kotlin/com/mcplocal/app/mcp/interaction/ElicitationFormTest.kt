package com.mcplocal.app.mcp.interaction

import io.modelcontextprotocol.kotlin.sdk.types.BooleanSchema
import io.modelcontextprotocol.kotlin.sdk.types.ElicitRequestParams
import io.modelcontextprotocol.kotlin.sdk.types.EnumOption
import io.modelcontextprotocol.kotlin.sdk.types.IntegerSchema
import io.modelcontextprotocol.kotlin.sdk.types.LegacyTitledEnumSchema
import io.modelcontextprotocol.kotlin.sdk.types.StringSchema
import io.modelcontextprotocol.kotlin.sdk.types.StringSchemaFormat
import io.modelcontextprotocol.kotlin.sdk.types.TitledSingleSelectEnumSchema
import io.modelcontextprotocol.kotlin.sdk.types.UntitledMultiSelectEnumSchema
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ElicitationFormTest {

    private val schema = ElicitRequestParams.RequestedSchema(
        properties = mapOf(
            "city" to StringSchema(title = "City", default = "Pune"),
            "email" to StringSchema(format = StringSchemaFormat.Email),
            "guests" to IntegerSchema(minimum = 1, maximum = 10),
            "confirm" to BooleanSchema(title = "Confirm booking"),
            "size" to TitledSingleSelectEnumSchema(oneOf = listOf(EnumOption("s", "Small"), EnumOption("l", "Large"))),
        ),
        required = listOf("city", "guests", "size"),
    )

    private fun fields() = (buildElicitationForm(schema) as ElicitationFormBuild.Supported).fields

    @Test
    fun `fields keep schema titles, required flags and defaults`() {
        val fields = fields().associateBy { it.key }

        assertEquals("City", fields.getValue("city").label)
        assertEquals("Pune", fields.getValue("city").initialValue)
        assertTrue(fields.getValue("city").required)
        assertEquals("email", fields.getValue("email").label)
        assertEquals("false", fields.getValue("confirm").initialValue)
        assertEquals(
            listOf(ChoiceOption("s", "Small"), ChoiceOption("l", "Large")),
            (fields.getValue("size") as ElicitationField.Choice).options,
        )
    }

    @Test
    fun `legacy enum names become option labels`() {
        val legacy = ElicitRequestParams.RequestedSchema(
            properties = mapOf("tier" to LegacyTitledEnumSchema(enumValues = listOf("a", "b"), enumNames = listOf("Alpha", "Beta"))),
        )
        val field = (buildElicitationForm(legacy) as ElicitationFormBuild.Supported).fields.single() as ElicitationField.Choice

        assertEquals(listOf(ChoiceOption("a", "Alpha"), ChoiceOption("b", "Beta")), field.options)
    }

    @Test
    fun `multi-select makes the whole form unsupported`() {
        val multi = ElicitRequestParams.RequestedSchema(
            properties = mapOf("tags" to UntitledMultiSelectEnumSchema(items = UntitledMultiSelectEnumSchema.Items(listOf("x")))),
        )

        assertTrue(buildElicitationForm(multi) is ElicitationFormBuild.Unsupported)
    }

    @Test
    fun `valid input becomes typed JSON and blank optional fields are left out`() {
        val result = validateElicitationInput(
            fields(),
            mapOf("city" to " Mumbai ", "email" to "", "guests" to "3", "confirm" to "true", "size" to "l"),
        )

        assertEquals(
            ElicitationValidation.Valid(
                JsonObject(
                    mapOf(
                        "city" to JsonPrimitive("Mumbai"),
                        "guests" to JsonPrimitive(3),
                        "confirm" to JsonPrimitive(true),
                        "size" to JsonPrimitive("l"),
                    ),
                ),
            ),
            result,
        )
    }

    @Test
    fun `missing required fields, bad formats and out-of-range numbers are reported per field`() {
        val result = validateElicitationInput(
            fields(),
            mapOf("city" to "", "email" to "not-an-email", "guests" to "11", "confirm" to "false", "size" to "m"),
        ) as ElicitationValidation.Invalid

        assertEquals(setOf("city", "email", "guests", "size"), result.errors.keys)
        assertEquals("Required", result.errors["city"])
        assertEquals("Must be at most 10", result.errors["guests"])
    }

    @Test
    fun `non-numeric text in a number field is rejected`() {
        val result = validateElicitationInput(
            fields(),
            mapOf("city" to "Pune", "guests" to "three", "size" to "s"),
        ) as ElicitationValidation.Invalid

        assertEquals("Enter a whole number", result.errors["guests"])
    }

    @Test
    fun `date and uri formats are checked`() {
        val dated = listOf(
            ElicitationField.Text("day", "Day", null, true, StringSchemaFormat.Date, null, null, ""),
            ElicitationField.Text("link", "Link", null, true, StringSchemaFormat.Uri, null, null, ""),
        )

        assertTrue(validateElicitationInput(dated, mapOf("day" to "2026-12-21", "link" to "https://example.com")) is ElicitationValidation.Valid)
        val bad = validateElicitationInput(dated, mapOf("day" to "21/12/2026", "link" to "example")) as ElicitationValidation.Invalid
        assertEquals(setOf("day", "link"), bad.errors.keys)
    }
}
