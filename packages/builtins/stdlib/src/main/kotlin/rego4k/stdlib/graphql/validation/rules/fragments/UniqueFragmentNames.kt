package rego4k.stdlib.graphql.validation.rules.fragments

import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.validation.Rule

/** Two fragment definitions must not have the same name. */
internal val UniqueFragmentNames = Rule("UniqueFragmentNames") { events, report ->
    val seen = HashSet<String>()
    events.fragment.add { _, fragment ->
        if (!seen.add(fragment.name)) report(GraphQLError("There can be only one fragment named \"${fragment.name}\".", fragment.position))
    }
}
