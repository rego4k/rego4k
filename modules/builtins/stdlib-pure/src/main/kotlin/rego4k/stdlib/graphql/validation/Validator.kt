package rego4k.stdlib.graphql.validation

import rego4k.stdlib.graphql.ast.QueryDocument
import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.schema.Schema
import rego4k.optins.Rego4kVolatile

/**
 * Validates a query document, as gqlparser's `ValidateWithRules`. Each rule adds its observers in the order of the rule names.
 * Then one walk of the document calls the observers. The result has all the errors, in the order in which the observers found them.
 */
@Rego4kVolatile fun validate(schema: Schema, document: QueryDocument, rules: List<Rule>): List<GraphQLError> {
    val errors = ArrayList<GraphQLError>()
    val events = Events()
    for (rule in rules.sortedBy { it.name }) rule.observe(events) { errors += it }
    Walker(schema, document, events).walk()
    return errors
}
