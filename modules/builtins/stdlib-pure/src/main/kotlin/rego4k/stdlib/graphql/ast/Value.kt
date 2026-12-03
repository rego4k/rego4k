package rego4k.stdlib.graphql.ast

import rego4k.optins.Rego4kVolatile

/** The kinds of values. The ordinal is the `Kind` number of gqlparser, which the AST objects of OPA hold. */
@Rego4kVolatile enum class ValueKind { Variable, IntValue, FloatValue, StringValue, BlockValue, BooleanValue, NullValue, EnumValue, ListValue, ObjectValue }

/** An item of a list value (with an empty [name]) or a field of an object value. */
@Rego4kVolatile class ChildValue(val name: String, val value: Value, val position: Position? = null)

/**
 * A value in a query or in a schema. The validation walker sets the `var` properties, as gqlparser does.
 * The walker visits a value again for each spread of its fragment, so a property can keep a value of an earlier visit.
 */
@Rego4kVolatile class Value(
    val raw: String, val children: List<ChildValue>, val kind: ValueKind, val position: Position? = null,
    var expectedTypeHasDefault: Boolean = false,
) {
    var definition: Definition? = null
    var variableDefinition: VariableDefinition? = null
    var expectedType: Type? = null

    /** gqlparser's `Value.String`: the value as GraphQL text. */
    override fun toString(): String = when (kind) {
        ValueKind.Variable -> "$$raw"
        ValueKind.StringValue, ValueKind.BlockValue -> quote(raw)
        ValueKind.ListValue -> children.joinToString(",", "[", "]") { it.value.toString() }
        ValueKind.ObjectValue -> children.joinToString(",", "{", "}") { "${it.name}:${it.value}" }
        else -> raw
    }

    /**
     * Tells if gqlparser's `Value.Value(nil)` gives an error. This occurs if an int is not a 64-bit integer,
     * a float is out of range, or a boolean of an AST object is not a Go boolean. A variable gives the result of its default value.
     */
    fun hasConversionError(): Boolean = when (kind) {
        ValueKind.Variable -> variableDefinition?.defaultValue?.hasConversionError() ?: false
        ValueKind.IntValue -> raw.toLongOrNull() == null
        ValueKind.FloatValue -> !goSpecialFloat.matches(raw) && !(goDecimalFloat.matches(raw) && raw.toDouble().isFinite())
        ValueKind.BooleanValue -> raw !in goBooleans
        ValueKind.ListValue, ValueKind.ObjectValue -> children.any { it.value.hasConversionError() }
        else -> false
    }

    private companion object {
        val goDecimalFloat = Regex("[+-]?(\\d+\\.?\\d*|\\.\\d+)([eE][+-]?\\d+)?")
        val goSpecialFloat = Regex("[+-]?(inf|infinity)|nan", RegexOption.IGNORE_CASE)
        val goBooleans = setOf("1", "t", "T", "TRUE", "true", "True", "0", "f", "F", "FALSE", "false", "False")

        /** gqlparser's `quoteString`: a GraphQL string literal, with the escapes of graphql-js. */
        fun quote(s: String): String {
            val out = StringBuilder("\"")
            s.codePoints().forEach { c ->
                when (c) {
                    '"'.code -> out.append("\\\"")
                    '\\'.code -> out.append("\\\\")
                    '\b'.code -> out.append("\\b")
                    0x0c -> out.append("\\f")
                    '\n'.code -> out.append("\\n")
                    '\r'.code -> out.append("\\r")
                    '\t'.code -> out.append("\\t")
                    else -> if (c < 0x20 || c in 0x7f..0x9f) out.append("\\u00%02X".format(c)) else out.appendCodePoint(c)
                }
            }
            return out.append('"').toString()
        }
    }
}
