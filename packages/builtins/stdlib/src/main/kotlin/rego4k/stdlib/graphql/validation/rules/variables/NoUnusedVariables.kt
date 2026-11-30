package rego4k.stdlib.graphql.validation.rules.variables

import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.validation.Rule

/** An operation must use each variable that it defines, also in the fragments that it spreads. */
internal val NoUnusedVariables = Rule("NoUnusedVariables") { events, report ->
    events.operation.add { _, operation ->
        for (varDef in operation.variableDefinitions) {
            if (varDef.used) continue
            val message = if (operation.name != "") "Variable \"$${varDef.variable}\" is never used in operation \"${operation.name}\"."
            else "Variable \"$${varDef.variable}\" is never used."
            report(GraphQLError(message, varDef.position))
        }
    }
}
