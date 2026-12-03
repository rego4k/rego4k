package rego4k.stdlib.graphql.validation.rules.fragments

import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.validation.Rule

/** Each fragment spread must refer to a fragment definition of the document. */
internal val KnownFragmentNames = Rule("KnownFragmentNames") { events, report ->
    events.fragmentSpread.add { _, spread ->
        if (spread.definition == null) report(GraphQLError("Unknown fragment \"${spread.name}\".", spread.position))
    }
}
