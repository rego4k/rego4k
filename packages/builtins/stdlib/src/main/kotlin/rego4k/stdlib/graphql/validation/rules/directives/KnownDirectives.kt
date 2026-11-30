package rego4k.stdlib.graphql.validation.rules.directives

import rego4k.stdlib.graphql.ast.Position
import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.validation.Rule

/**
 * The schema must define each directive, for the location of the directive. The rule reports a directive at a wrong
 * location one time, also if the walker visits its fragment more than one time.
 */
internal val KnownDirectives = Rule("KnownDirectives") { events, report ->
    val seen = HashSet<Pair<String, Position?>>()
    events.directive.add { _, directive ->
        val def = directive.definition
        if (def == null) {
            report(GraphQLError("Unknown directive \"@${directive.name}\".", directive.position))
        } else if (directive.location.name !in def.locations && seen.add(directive.name to directive.position)) {
            report(GraphQLError("Directive \"@${directive.name}\" may not be used on ${directive.location}.", directive.position))
        }
    }
}
