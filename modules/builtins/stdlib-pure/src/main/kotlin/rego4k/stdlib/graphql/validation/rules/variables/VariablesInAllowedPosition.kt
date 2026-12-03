package rego4k.stdlib.graphql.validation.rules.variables

import rego4k.stdlib.graphql.ast.ValueKind
import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.validation.Rule
import rego4k.optins.Rego4kVolatile

/**
 * The type of a variable must fit the type that its position expects. A variable for a field of a `@oneOf` input object
 * must have a non-null type.
 */
@Rego4kVolatile val VariablesInAllowedPosition = Rule("VariablesInAllowedPosition") { events, report ->
    events.value.add { walker, value ->
        val expected = value.expectedType
        val varDef = value.variableDefinition
        if (value.kind != ValueKind.Variable || expected == null || varDef == null || walker.currentOperation == null) return@add
        // A default value of the variable, or of the position, permits a null value.
        val hasDefault = varDef.defaultValue != null && varDef.defaultValue.kind != ValueKind.NullValue
        val allowed = if (hasDefault || value.expectedTypeHasDefault) expected.withNonNull(false) else expected
        if (!varDef.type.isCompatible(allowed)) {
            report(GraphQLError("Variable \"$value\" of type \"${varDef.type}\" used in position expecting type \"$expected\".", value.position))
        }
    }
    events.value.add { _, value ->
        val def = value.definition
        if (value.kind != ValueKind.ObjectValue || def == null || def.directives.none { it.name == "oneOf" }) return@add
        for (child in value.children) {
            val fieldValue = child.value
            val varDef = fieldValue.variableDefinition
            if (fieldValue.kind != ValueKind.Variable || varDef == null || varDef.type.nonNull) continue
            report(GraphQLError(
                "Variable \"$fieldValue\" is of type \"${varDef.type}\" but must be non-nullable to be used for OneOf Input Object \"${def.name}\".",
                varDef.position, fieldValue.position,
            ))
        }
    }
}
