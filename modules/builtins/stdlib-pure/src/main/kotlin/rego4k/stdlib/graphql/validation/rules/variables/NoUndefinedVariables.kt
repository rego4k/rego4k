package rego4k.stdlib.graphql.validation.rules.variables

import rego4k.stdlib.graphql.ast.ValueKind
import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.validation.Rule
import rego4k.optins.Rego4kVolatile

/** An operation must define each variable that it uses, also in the fragments that it spreads. */
@Rego4kVolatile val NoUndefinedVariables = Rule("NoUndefinedVariables") { events, report ->
    events.value.add { walker, value ->
        val operation = walker.currentOperation
        if (operation == null || value.kind != ValueKind.Variable || value.variableDefinition != null) return@add
        val message = if (operation.name != "") "Variable \"$value\" is not defined by operation \"${operation.name}\"." else "Variable \"$value\" is not defined."
        report(GraphQLError(message, value.position))
    }
}
