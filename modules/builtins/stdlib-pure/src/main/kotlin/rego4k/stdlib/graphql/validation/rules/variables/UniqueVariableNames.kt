package rego4k.stdlib.graphql.validation.rules.variables

import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.validation.Rule

/** Two variables of an operation must not have the same name. The rule reports each name one time, at its second definition. */
internal val UniqueVariableNames = Rule("UniqueVariableNames") { events, report ->
    events.operation.add { _, operation ->
        val count = HashMap<String, Int>()
        for (varDef in operation.variableDefinitions) {
            if (count.merge(varDef.variable, 1, Int::plus) == 2) {
                report(GraphQLError("There can be only one variable named \"$${varDef.variable}\".", varDef.position))
            }
        }
    }
}
