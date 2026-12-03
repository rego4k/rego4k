package rego4k.stdlib.graphql.validation.rules.fragments

import rego4k.stdlib.graphql.ast.Field
import rego4k.stdlib.graphql.ast.FragmentDefinition
import rego4k.stdlib.graphql.ast.FragmentSpread
import rego4k.stdlib.graphql.ast.InlineFragment
import rego4k.stdlib.graphql.ast.Selection
import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.validation.Rule
import rego4k.optins.Rego4kVolatile

/**
 * A fragment must not spread itself, directly or through other fragments. The rule follows the spreads of each
 * fragment definition, and examines each fragment one time in the document.
 */
@Rego4kVolatile val NoFragmentCycles = Rule("NoFragmentCycles") { events, report ->
    val visited = HashSet<String>()
    events.fragment.add { walker, start ->
        val spreadPath = ArrayList<FragmentSpread>()
        val spreadPathIndexByName = HashMap<String, Int>()
        fun follow(fragment: FragmentDefinition) {
            if (!visited.add(fragment.name)) return
            val spreads = fragmentSpreads(fragment.selectionSet)
            if (spreads.isEmpty()) return
            spreadPathIndexByName[fragment.name] = spreadPath.size
            for (spread in spreads) {
                val cycleIndex = spreadPathIndexByName[spread.name]
                spreadPath += spread
                if (cycleIndex == null) {
                    walker.document.fragments.firstOrNull { it.name == spread.name }?.let { follow(it) }
                } else {
                    val via = spreadPath.subList(cycleIndex, spreadPath.size - 1).joinToString(", ") { "\"${it.name}\"" }
                    report(GraphQLError("Cannot spread fragment \"${spread.name}\" within itself${if (via.isEmpty()) "" else " via $via"}.", spread.position))
                }
                spreadPath.removeAt(spreadPath.size - 1)
            }
            spreadPathIndexByName.remove(fragment.name)
        }
        follow(start)
    }
}

/** The fragment spreads of a selection set, at each depth, in the order of gqlparser's `getFragmentSpreads` (a stack of selection sets). */
private fun fragmentSpreads(selectionSet: List<Selection>): List<FragmentSpread> {
    val spreads = ArrayList<FragmentSpread>()
    val setsToVisit = ArrayDeque(listOf(selectionSet))
    while (setsToVisit.isNotEmpty()) {
        for (selection in setsToVisit.removeLast()) when (selection) {
            is FragmentSpread -> spreads += selection
            is Field -> setsToVisit.addLast(selection.selectionSet)
            is InlineFragment -> setsToVisit.addLast(selection.selectionSet)
        }
    }
    return spreads
}
