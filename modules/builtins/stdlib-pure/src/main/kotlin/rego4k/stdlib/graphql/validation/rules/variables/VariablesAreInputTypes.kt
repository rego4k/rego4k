package rego4k.stdlib.graphql.validation.rules.variables

import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.validation.Rule
import rego4k.optins.Rego4kVolatile

/** The type of a variable must be a scalar, an enum or an input object. */
@Rego4kVolatile val VariablesAreInputTypes = Rule("VariablesAreInputTypes") { events, report ->
    events.operation.add { _, operation ->
        for (varDef in operation.variableDefinitions) {
            val def = varDef.definition ?: continue
            if (!def.isInputType) report(GraphQLError("Variable \"$${varDef.variable}\" cannot be non-input type \"${varDef.type}\".", varDef.position))
        }
    }
}
