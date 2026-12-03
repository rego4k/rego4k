package rego4k.stdlib.graphql.validation.rules.operations

import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.validation.Rule
import rego4k.optins.Rego4kVolatile

/** Two operations must not have the same name. As in gqlparser, two operations without a name also have the same name. */
@Rego4kVolatile val UniqueOperationNames = Rule("UniqueOperationNames") { events, report ->
    val seen = HashSet<String>()
    events.operation.add { _, operation ->
        if (!seen.add(operation.name)) report(GraphQLError("There can be only one operation named \"${operation.name}\".", operation.position))
    }
}
