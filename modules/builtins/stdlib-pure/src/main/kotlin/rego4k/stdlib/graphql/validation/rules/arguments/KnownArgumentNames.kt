package rego4k.stdlib.graphql.validation.rules.arguments

import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.validation.Rule
import rego4k.stdlib.graphql.validation.suggestQuoted
import rego4k.optins.Rego4kVolatile

/** The field or the directive must define each argument. The message suggests the arguments with a similar name. */
@Rego4kVolatile val KnownArgumentNames = Rule("KnownArgumentNames") { events, report ->
    events.field.add { _, field ->
        val def = field.definition ?: return@add
        val parent = field.objectDefinition ?: return@add
        for (arg in field.arguments) {
            if (def.arguments.any { it.name == arg.name }) continue
            val suggestion = suggestQuoted("Did you mean", arg.name, def.arguments.map { it.name })
            report(GraphQLError("Unknown argument \"${arg.name}\" on field \"${parent.name}.${field.name}\".$suggestion", field.position))
        }
    }
    events.directive.add { _, directive ->
        val def = directive.definition ?: return@add
        for (arg in directive.arguments) {
            if (def.arguments.any { it.name == arg.name }) continue
            val suggestion = suggestQuoted("Did you mean", arg.name, def.arguments.map { it.name })
            report(GraphQLError("Unknown argument \"${arg.name}\" on directive \"@${directive.name}\".$suggestion", directive.position))
        }
    }
}
