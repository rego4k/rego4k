package rego4k.stdlib.graphql.validation.rules.arguments

import rego4k.stdlib.graphql.ast.Argument
import rego4k.stdlib.graphql.ast.FieldDefinition
import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.validation.Rule
import rego4k.optins.Rego4kVolatile

/** A field or a directive must have each argument of a non-null type without a default value. An explicit `null` is an argument. */
@Rego4kVolatile val ProvidedRequiredArguments = Rule("ProvidedRequiredArguments") { events, report ->
    events.field.add { _, field ->
        val def = field.definition ?: return@add
        for (argDef in missingArguments(def.arguments, field.arguments)) {
            report(GraphQLError("Field \"${field.name}\" argument \"${argDef.name}\" of type \"${argDef.type}\" is required, but it was not provided.", field.position))
        }
    }
    events.directive.add { _, directive ->
        val def = directive.definition ?: return@add
        for (argDef in missingArguments(def.arguments, directive.arguments)) {
            report(GraphQLError("Directive \"@${def.name}\" argument \"${argDef.name}\" of type \"${argDef.type}\" is required, but it was not provided.", directive.position))
        }
    }
}

private fun missingArguments(defs: List<FieldDefinition>, args: List<Argument>): List<FieldDefinition> =
    defs.filter { def -> def.type.nonNull && def.defaultValue == null && args.none { it.name == def.name } }
