package com.mcplocal.app.mcp.interaction

import io.modelcontextprotocol.kotlin.sdk.types.BooleanSchema
import io.modelcontextprotocol.kotlin.sdk.types.DoubleSchema
import io.modelcontextprotocol.kotlin.sdk.types.ElicitRequestParams
import io.modelcontextprotocol.kotlin.sdk.types.IntegerSchema
import io.modelcontextprotocol.kotlin.sdk.types.LegacyTitledEnumSchema
import io.modelcontextprotocol.kotlin.sdk.types.MultiSelectEnumSchema
import io.modelcontextprotocol.kotlin.sdk.types.StringSchema
import io.modelcontextprotocol.kotlin.sdk.types.StringSchemaFormat
import io.modelcontextprotocol.kotlin.sdk.types.TitledSingleSelectEnumSchema
import io.modelcontextprotocol.kotlin.sdk.types.UntitledSingleSelectEnumSchema
import java.net.URI
import java.time.LocalDate
import java.time.OffsetDateTime
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** One input in an elicitation form, built from the server's requested schema. */
sealed interface ElicitationField {
    val key: String
    val label: String
    val description: String?
    val required: Boolean

    /** The value the form starts with, in the same string form the UI edits. */
    val initialValue: String

    data class Text(
        override val key: String,
        override val label: String,
        override val description: String?,
        override val required: Boolean,
        val format: StringSchemaFormat?,
        val minLength: Int?,
        val maxLength: Int?,
        override val initialValue: String,
    ) : ElicitationField

    data class WholeNumber(
        override val key: String,
        override val label: String,
        override val description: String?,
        override val required: Boolean,
        val minimum: Int?,
        val maximum: Int?,
        override val initialValue: String,
    ) : ElicitationField

    data class Decimal(
        override val key: String,
        override val label: String,
        override val description: String?,
        override val required: Boolean,
        val minimum: Double?,
        val maximum: Double?,
        override val initialValue: String,
    ) : ElicitationField

    /** Always submitted (a switch has no "empty" state); [initialValue] is "true" or "false". */
    data class Toggle(
        override val key: String,
        override val label: String,
        override val description: String?,
        override val required: Boolean,
        override val initialValue: String,
    ) : ElicitationField

    data class Choice(
        override val key: String,
        override val label: String,
        override val description: String?,
        override val required: Boolean,
        val options: List<ChoiceOption>,
        override val initialValue: String,
    ) : ElicitationField
}

data class ChoiceOption(val value: String, val label: String)

/** Result of turning a requested schema into a form. */
sealed interface ElicitationFormBuild {
    data class Supported(val fields: List<ElicitationField>) : ElicitationFormBuild
    data class Unsupported(val reason: String) : ElicitationFormBuild
}

/** Result of checking what the user typed against the form. */
sealed interface ElicitationValidation {
    data class Valid(val content: JsonObject) : ElicitationValidation

    /** Field key → message to show under that field. */
    data class Invalid(val errors: Map<String, String>) : ElicitationValidation
}

/**
 * Builds a form from an elicitation schema. The MCP spec limits these
 * schemas to a flat object of primitive fields; everything in that set is
 * supported except multi-select lists, which make the whole request
 * [ElicitationFormBuild.Unsupported] (the caller then declines it) rather
 * than showing a form that silently drops a field the server asked for.
 */
// LegacyTitledEnumSchema is deprecated in the SDK but still sent by older servers, so it stays supported.
@Suppress("DEPRECATION")
fun buildElicitationForm(schema: ElicitRequestParams.RequestedSchema): ElicitationFormBuild {
    val required = schema.required.orEmpty().toSet()
    val fields = schema.properties.map { (key, definition) ->
        val isRequired = key in required
        when (definition) {
            is StringSchema -> ElicitationField.Text(
                key = key,
                label = definition.title ?: key,
                description = definition.description,
                required = isRequired,
                format = definition.format,
                minLength = definition.minLength,
                maxLength = definition.maxLength,
                initialValue = definition.default.orEmpty(),
            )
            is IntegerSchema -> ElicitationField.WholeNumber(
                key = key,
                label = definition.title ?: key,
                description = definition.description,
                required = isRequired,
                minimum = definition.minimum,
                maximum = definition.maximum,
                initialValue = definition.default?.toString().orEmpty(),
            )
            is DoubleSchema -> ElicitationField.Decimal(
                key = key,
                label = definition.title ?: key,
                description = definition.description,
                required = isRequired,
                minimum = definition.minimum,
                maximum = definition.maximum,
                initialValue = definition.default?.toString().orEmpty(),
            )
            is BooleanSchema -> ElicitationField.Toggle(
                key = key,
                label = definition.title ?: key,
                description = definition.description,
                required = isRequired,
                initialValue = (definition.default ?: false).toString(),
            )
            is UntitledSingleSelectEnumSchema -> ElicitationField.Choice(
                key = key,
                label = definition.title ?: key,
                description = definition.description,
                required = isRequired,
                options = definition.enumValues.map { ChoiceOption(it, it) },
                initialValue = definition.default.orEmpty(),
            )
            is TitledSingleSelectEnumSchema -> ElicitationField.Choice(
                key = key,
                label = definition.title ?: key,
                description = definition.description,
                required = isRequired,
                options = definition.oneOf.map { ChoiceOption(it.const, it.title) },
                initialValue = definition.default.orEmpty(),
            )
            is LegacyTitledEnumSchema -> ElicitationField.Choice(
                key = key,
                label = definition.title ?: key,
                description = definition.description,
                required = isRequired,
                options = definition.enumValues.mapIndexed { index, value ->
                    ChoiceOption(value, definition.enumNames?.getOrNull(index) ?: value)
                },
                initialValue = definition.default.orEmpty(),
            )
            is MultiSelectEnumSchema ->
                return ElicitationFormBuild.Unsupported("field '$key' is a multi-select list, which this app does not support yet")
        }
    }
    return ElicitationFormBuild.Supported(fields)
}

/**
 * Checks [values] (field key → what the user entered, as text; "true"/"false"
 * for toggles, the option value for choices) and builds the response content.
 * Blank optional fields are left out of the content entirely, as the spec
 * expects, rather than sent as empty strings.
 */
fun validateElicitationInput(fields: List<ElicitationField>, values: Map<String, String>): ElicitationValidation {
    val errors = mutableMapOf<String, String>()
    val content = mutableMapOf<String, JsonElement>()
    for (field in fields) {
        val raw = values[field.key].orEmpty().trim()
        if (field !is ElicitationField.Toggle && raw.isEmpty()) {
            if (field.required) errors[field.key] = "Required"
            continue
        }
        when (val checked = checkField(field, raw)) {
            is FieldCheck.Ok -> content[field.key] = checked.value
            is FieldCheck.Error -> errors[field.key] = checked.message
        }
    }
    return if (errors.isEmpty()) ElicitationValidation.Valid(JsonObject(content)) else ElicitationValidation.Invalid(errors)
}

private sealed interface FieldCheck {
    data class Ok(val value: JsonElement) : FieldCheck
    data class Error(val message: String) : FieldCheck
}

private fun checkField(field: ElicitationField, raw: String): FieldCheck = when (field) {
    is ElicitationField.Text -> checkText(field, raw)
    is ElicitationField.WholeNumber -> {
        val number = raw.toIntOrNull()
        when {
            number == null -> FieldCheck.Error("Enter a whole number")
            field.minimum != null && number < field.minimum -> FieldCheck.Error("Must be at least ${field.minimum}")
            field.maximum != null && number > field.maximum -> FieldCheck.Error("Must be at most ${field.maximum}")
            else -> FieldCheck.Ok(JsonPrimitive(number))
        }
    }
    is ElicitationField.Decimal -> {
        val number = raw.toDoubleOrNull()?.takeIf { it.isFinite() }
        when {
            number == null -> FieldCheck.Error("Enter a number")
            field.minimum != null && number < field.minimum -> FieldCheck.Error("Must be at least ${field.minimum}")
            field.maximum != null && number > field.maximum -> FieldCheck.Error("Must be at most ${field.maximum}")
            else -> FieldCheck.Ok(JsonPrimitive(number))
        }
    }
    is ElicitationField.Toggle -> FieldCheck.Ok(JsonPrimitive(raw.toBooleanStrictOrNull() ?: false))
    is ElicitationField.Choice ->
        if (field.options.any { it.value == raw }) FieldCheck.Ok(JsonPrimitive(raw)) else FieldCheck.Error("Pick one of the options")
}

private fun checkText(field: ElicitationField.Text, raw: String): FieldCheck {
    if (field.minLength != null && raw.length < field.minLength) return FieldCheck.Error("At least ${field.minLength} characters")
    if (field.maxLength != null && raw.length > field.maxLength) return FieldCheck.Error("At most ${field.maxLength} characters")
    val formatOk = when (field.format) {
        null -> true
        StringSchemaFormat.Email -> EMAIL.matches(raw)
        StringSchemaFormat.Uri -> runCatching { URI(raw).scheme != null }.getOrDefault(false)
        StringSchemaFormat.Date -> runCatching { LocalDate.parse(raw) }.isSuccess
        StringSchemaFormat.DateTime -> runCatching { OffsetDateTime.parse(raw) }.isSuccess
    }
    if (!formatOk) return FieldCheck.Error(formatHint(field.format))
    return FieldCheck.Ok(JsonPrimitive(raw))
}

/** Hint shown under a text field with a [format], both as a placeholder and as the error. */
fun formatHint(format: StringSchemaFormat?): String = when (format) {
    null -> ""
    StringSchemaFormat.Email -> "Enter an email address, like name@example.com"
    StringSchemaFormat.Uri -> "Enter a full link, like https://example.com"
    StringSchemaFormat.Date -> "Enter a date as YYYY-MM-DD"
    StringSchemaFormat.DateTime -> "Enter a date and time like 2026-12-21T14:30:00+05:30"
}

private val EMAIL = Regex("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")
