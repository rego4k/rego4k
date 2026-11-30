package rego4k.stdlib.graphql.validation.rules.operations

import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.validation.Rule

/** The schema must have a root type for the type of each operation. */
internal val KnownRootType = Rule("KnownRootType") { events, report ->
    events.operation.add { walker, operation ->
        if (walker.schema.rootType(operation.operation) == null) {
            report(GraphQLError("Schema does not support operation type \"${operation.operation}\"", operation.position))
        }
    }
}
