package rego4k.stdlib.graphql.validation.rules.overlaps

import rego4k.stdlib.graphql.ast.Field
import rego4k.stdlib.graphql.ast.FragmentSpread
import rego4k.stdlib.graphql.ast.InlineFragment
import rego4k.stdlib.graphql.ast.Selection
import rego4k.optins.Rego4kVolatile

/**
 * The fields of a selection set and of its inline fragments, by response name in the order of the first field, and the
 * fragment spreads. The [ConflictFinder] compares collections by identity, so it collects each selection set one time.
 */
@Rego4kVolatile class CollectedFields(val fields: Map<String, List<Field>>, val spreads: List<FragmentSpread>) {
    companion object {
        fun of(selectionSet: List<Selection>): CollectedFields {
            val fields = LinkedHashMap<String, MutableList<Field>>()
            val spreads = ArrayList<FragmentSpread>()
            fun walk(selections: List<Selection>) {
                for (selection in selections) when (selection) {
                    is Field -> fields.getOrPut(selection.responseName) { ArrayList() } += selection
                    is InlineFragment -> walk(selection.selectionSet)
                    is FragmentSpread -> spreads += selection
                }
            }
            walk(selectionSet)
            return CollectedFields(fields, spreads)
        }
    }
}
