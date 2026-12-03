package rego4k.stdlib.graphql.validation.rules.fragments

import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.validation.Rule
import rego4k.optins.Rego4kVolatile

/** Each fragment spread must refer to a fragment definition of the document. */
@Rego4kVolatile val KnownFragmentNames = Rule("KnownFragmentNames") { events, report ->
    events.fragmentSpread.add { _, spread ->
        if (spread.definition == null) report(GraphQLError("Unknown fragment \"${spread.name}\".", spread.position))
    }
}
