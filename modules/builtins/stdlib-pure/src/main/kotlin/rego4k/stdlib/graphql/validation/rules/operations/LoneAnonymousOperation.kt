package rego4k.stdlib.graphql.validation.rules.operations

import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.validation.Rule
import rego4k.optins.Rego4kVolatile

/** An operation without a name must be the only operation of the document. */
@Rego4kVolatile val LoneAnonymousOperation = Rule("LoneAnonymousOperation") { events, report ->
    events.operation.add { walker, operation ->
        if (operation.name == "" && walker.document.operations.size > 1) {
            report(GraphQLError("This anonymous operation must be the only defined operation.", operation.position))
        }
    }
}
