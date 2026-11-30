package rego4k.stdlib.graphql.validation

import rego4k.stdlib.graphql.errors.GraphQLError

/**
 * A validation rule, as gqlparser's `core.Rule`. For each validation, [observe] adds the observers of the rule to the
 * events. An observer gives each error to the report function.
 */
internal class Rule(val name: String, val observe: (events: Events, report: (GraphQLError) -> Unit) -> Unit)
