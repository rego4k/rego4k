package rego4k.stdlib.graphql.validation.rules.values

import rego4k.stdlib.graphql.ast.Definition
import rego4k.stdlib.graphql.ast.Type
import rego4k.stdlib.graphql.ast.Value
import rego4k.stdlib.graphql.ast.ValueKind
import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.validation.Rule
import rego4k.stdlib.graphql.validation.suggestQuoted
import rego4k.optins.Rego4kVolatile

private val builtInScalars = setOf("Int", "Float", "String", "Boolean", "ID")

/**
 * A literal value must fit the type that its position expects. A custom scalar accepts each value. The messages about enums
 * and the fields of input objects suggest the names that are similar.
 */
@Rego4kVolatile val ValuesOfCorrectType = Rule("ValuesOfCorrectType") { events, report ->
    events.value.add { _, value ->
        val def = value.definition ?: return@add
        val expected = value.expectedType ?: return@add
        fun unexpectedType() = report(GraphQLError(unexpectedTypeMessage(value, def, expected), value.position))
        if (value.kind == ValueKind.NullValue && expected.nonNull) report(GraphQLError("Expected value of type \"$expected\", found $value.", value.position))
        if (def.kind == "SCALAR" && def.name !in builtInScalars) return@add
        val enumValues = if (def.kind == "ENUM") def.enumValues.map { it.name } else emptyList()
        if (value.hasConversionError()) unexpectedType()
        when (value.kind) {
            ValueKind.NullValue, ValueKind.Variable -> {}
            ValueKind.ListValue -> if (expected.elem == null) unexpectedType()
            ValueKind.IntValue -> if (def.name !in setOf("Int", "Float", "ID")) unexpectedType()
            ValueKind.FloatValue -> if (def.name != "Float") unexpectedType()
            ValueKind.BooleanValue -> if (def.name != "Boolean") unexpectedType()
            ValueKind.StringValue, ValueKind.BlockValue -> when {
                def.kind == "ENUM" -> report(GraphQLError(
                    "Enum \"$expected\" cannot represent non-enum value: $value." + suggestQuoted("Did you mean the enum value", value.raw, enumValues),
                    value.position,
                ))
                def.name != "String" && def.name != "ID" -> unexpectedType()
            }
            // gqlparser suggests the values of the enum here, but the type is not an enum, so there are no suggestions.
            ValueKind.EnumValue -> when {
                def.kind != "ENUM" -> unexpectedType()
                enumValues.none { it == value.raw } -> report(GraphQLError(
                    "Value \"$value\" does not exist in \"$expected\" enum." + suggestQuoted("Did you mean the enum value", value.raw, enumValues),
                    value.position,
                ))
            }
            ValueKind.ObjectValue -> checkObject(value, def, report)
        }
    }
}

/** The checks of an object value: the required fields, the `@oneOf` directive and the unknown fields. */
private fun checkObject(value: Value, def: Definition, report: (GraphQLError) -> Unit) {
    for (field in def.fields) {
        if (field.type.nonNull && value.children.none { it.name == field.name } && field.defaultValue == null) {
            report(GraphQLError("Field \"${def.name}.${field.name}\" of required type \"${field.type}\" was not provided.", value.position))
        }
    }
    for (directive in def.directives) {
        if (directive.name != "oneOf") continue
        if (value.children.size != 1) {
            report(GraphQLError("OneOf Input Object \"${def.name}\" must specify exactly one key.", value.position))
        } else if (value.children[0].value.kind == ValueKind.NullValue) {
            report(GraphQLError("Field \"${def.name}.${def.fields[0].name}\" must be non-null.", value.children[0].value.position))
        }
    }
    for (child in value.children) {
        if (def.field(child.name) != null) continue
        val suggestion = suggestQuoted("Did you mean", child.name, def.fields.map { it.name })
        report(GraphQLError("Field \"${child.name}\" is not defined by type \"${def.name}\".$suggestion", child.position))
    }
}

/** gqlparser's `unexpectedTypeMessageOnly`: the message for a value of a type that does not fit the [expected] type. */
private fun unexpectedTypeMessage(value: Value, def: Definition, expected: Type): String = when (expected.toString()) {
    "Int", "Int!" -> if (isOutOfInt32Range(value.raw)) "Int cannot represent non 32-bit signed integer value: $value" else "Int cannot represent non-integer value: $value"
    "String", "String!", "[String]" -> "String cannot represent a non string value: $value"
    "Boolean", "Boolean!" -> "Boolean cannot represent a non boolean value: $value"
    "Float", "Float!" -> "Float cannot represent non numeric value: $value"
    "ID", "ID!" -> "ID cannot represent a non-string and non-integer value: $value"
    else -> if (def.kind == "ENUM") "Enum \"$expected\" cannot represent non-enum value: $value." else "Expected value of type \"$expected\", found $value."
}

/** Tells if Go's `strconv.ParseInt(raw, 10, 32)` gives a range error: the text is a decimal integer, but not a 32-bit one. */
private fun isOutOfInt32Range(raw: String): Boolean = Regex("[+-]?[0-9]+").matches(raw) && raw.toIntOrNull() == null
