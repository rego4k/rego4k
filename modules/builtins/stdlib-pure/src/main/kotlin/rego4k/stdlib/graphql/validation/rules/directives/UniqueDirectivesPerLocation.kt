package rego4k.stdlib.graphql.validation.rules.directives

import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.validation.Rule
import rego4k.optins.Rego4kVolatile

/** A directive that is not repeatable must occur at most one time at a location. */
@Rego4kVolatile val UniqueDirectivesPerLocation = Rule("UniqueDirectivesPerLocation") { events, report ->
    events.directiveList.add { _, directives ->
        val seen = HashSet<String>()
        for (dir in directives) {
            if (dir.definition?.isRepeatable != true && dir.name in seen) {
                report(GraphQLError("The directive \"@${dir.name}\" can only be used once at this location.", dir.position))
            }
            seen += dir.name
        }
    }
}
