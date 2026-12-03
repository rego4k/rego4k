package rego4k.stdlib.graphql.validation.rules.fields

import rego4k.stdlib.graphql.ast.Field
import rego4k.stdlib.graphql.ast.FragmentSpread
import rego4k.stdlib.graphql.ast.InlineFragment
import rego4k.stdlib.graphql.ast.Selection
import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.validation.Rule
import rego4k.optins.Rego4kVolatile

/** An introspection field (`__schema` or `__type`) must not nest the list fields of `__Type` 3 or more times. */
@Rego4kVolatile val MaxIntrospectionDepth = Rule("MaxIntrospectionDepth") { events, report ->
    val checker = DepthChecker()
    events.field.add { _, field ->
        if ((field.name == "__schema" || field.name == "__type") && checker.exceeds(field, 0)) {
            report(GraphQLError("Maximum introspection depth exceeded", field.position))
        }
    }
}

/**
 * gqlparser's `depthChecker`. It keeps the result of each fragment at each depth for the whole document.
 * A fragment that the walk enters again (a cycle) exceeds the limit if the depth increased in the cycle.
 */
private class DepthChecker {
    private val visitedFragments = HashMap<String, Int>()
    private val memo = HashMap<Pair<String, Int>, Boolean>()

    fun exceeds(field: Field, depth: Int): Boolean {
        if (field.name !in listFields) return exceeds(field.selectionSet, depth)
        return depth + 1 >= MAX_LISTS_DEPTH || exceeds(field.selectionSet, depth + 1)
    }

    private fun exceeds(selectionSet: List<Selection>, depth: Int): Boolean = selectionSet.any {
        when (it) {
            is Field -> exceeds(it, depth)
            is FragmentSpread -> exceeds(it, depth)
            is InlineFragment -> exceeds(it.selectionSet, depth)
        }
    }

    private fun exceeds(spread: FragmentSpread, depth: Int): Boolean {
        visitedFragments[spread.name]?.let { entryDepth -> return depth > entryDepth }
        val fragment = spread.definition ?: return false
        val key = spread.name to depth
        memo[key]?.let { return it }
        visitedFragments[spread.name] = depth
        val exceeded = exceeds(fragment.selectionSet, depth)
        visitedFragments.remove(spread.name)
        memo[key] = exceeded
        return exceeded
    }

    private companion object {
        const val MAX_LISTS_DEPTH = 3
        val listFields = setOf("fields", "interfaces", "possibleTypes", "inputFields")
    }
}
