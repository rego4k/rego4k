package rego4k.stdlib.graphql.validation.rules.types

import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.validation.Rule
import rego4k.stdlib.graphql.validation.suggestQuoted
import rego4k.optins.Rego4kVolatile

/**
 * The schema must define the type of each variable and each type condition. For a fragment definition, the message
 * suggests the types with a similar name. gqlparser takes these types from a Go map, so the order of two types with the
 * same distance changes from run to run. Here they are in the order of their definitions.
 */
@Rego4kVolatile val KnownTypeNames = Rule("KnownTypeNames") { events, report ->
    events.variable.add { walker, variable ->
        val name = variable.type.name
        if (name !in walker.schema.types) report(GraphQLError("Unknown type \"$name\".", variable.position))
    }
    events.inlineFragment.add { walker, inlineFragment ->
        val name = inlineFragment.typeCondition
        if (name != "" && name !in walker.schema.types) report(GraphQLError("Unknown type \"$name\".", inlineFragment.position))
    }
    events.fragment.add { walker, fragment ->
        val name = fragment.typeCondition
        if (name in walker.schema.types) return@add
        report(GraphQLError("Unknown type \"$name\"." + suggestQuoted("Did you mean", name, walker.schema.types.keys.toList()), fragment.position))
    }
}
