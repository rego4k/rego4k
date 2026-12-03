package rego4k.stdlib.graphql.validation.rules.fragments

import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.validation.Rule
import rego4k.optins.Rego4kVolatile

/**
 * An operation must spread each fragment definition. As in gqlparser, the spreads count until the walker leaves the
 * first fragment definition. Thus the spreads in the first fragment definition also count.
 */
@Rego4kVolatile val NoUnusedFragments = Rule("NoUnusedFragments") { events, report ->
    var inFragmentDefinition = false
    val used = HashSet<String>()
    events.fragmentSpread.add { _, spread ->
        if (!inFragmentDefinition) used += spread.name
    }
    events.fragment.add { _, fragment ->
        inFragmentDefinition = true
        if (fragment.name !in used) report(GraphQLError("Fragment \"${fragment.name}\" is never used.", fragment.position))
    }
}
