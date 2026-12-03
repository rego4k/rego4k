package rego4k.stdlib.graphql.validation.rules.overlaps

import rego4k.stdlib.graphql.ast.Selection
import rego4k.stdlib.graphql.validation.Rule
import rego4k.stdlib.graphql.validation.Walker
import rego4k.optins.Rego4kVolatile

/**
 * Two fields with the same response name in a selection set (with its fragments) must be the same field with the same
 * arguments, unless their parent types are different object types. Their types must not conflict, and their subfields must
 * merge too. The [ConflictFinder] keeps its memos for the whole document, as gqlparser does.
 */
@Rego4kVolatile val OverlappingFieldsCanBeMerged = Rule("OverlappingFieldsCanBeMerged") { events, report ->
    var finder: ConflictFinder? = null
    fun check(walker: Walker, selectionSet: List<Selection>) {
        val f = finder ?: ConflictFinder(walker.schema).also { finder = it }
        for (conflict in f.findConflictsWithin(selectionSet)) report(conflict.error())
    }
    events.operation.add { walker, operation -> check(walker, operation.selectionSet) }
    // In a fragment definition, the fields are examined in the operations that spread the fragment, and in the fragment itself.
    events.field.add { walker, field -> if (walker.currentOperation != null) check(walker, field.selectionSet) }
    events.inlineFragment.add { walker, inlineFragment -> check(walker, inlineFragment.selectionSet) }
    events.fragment.add { walker, fragment -> check(walker, fragment.selectionSet) }
}
