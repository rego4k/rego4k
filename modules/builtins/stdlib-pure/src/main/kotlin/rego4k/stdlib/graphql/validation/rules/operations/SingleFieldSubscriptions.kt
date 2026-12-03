package rego4k.stdlib.graphql.validation.rules.operations

import rego4k.stdlib.go.GoFmt
import rego4k.stdlib.graphql.ast.Field
import rego4k.stdlib.graphql.ast.FragmentSpread
import rego4k.stdlib.graphql.ast.InlineFragment
import rego4k.stdlib.graphql.ast.Selection
import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.validation.Rule
import rego4k.optins.Rego4kVolatile

/** A subscription must select one top level field, and this field must not be an introspection field. */
@Rego4kVolatile val SingleFieldSubscriptions = Rule("SingleFieldSubscriptions") { events, report ->
    events.operation.add { walker, operation ->
        if (walker.schema.subscription == null || operation.operation != "subscription") return@add
        val fields = topFields(operation.selectionSet)
        val name = if (operation.name != "") "Subscription ${GoFmt.goQuote(operation.name)}" else "Anonymous Subscription"
        if (fields.size > 1) report(GraphQLError("$name must select only one top level field.", fields[1].position))
        for (field in fields) {
            if (field.name.startsWith("__")) report(GraphQLError("$name must not select an introspection top level field.", field.position))
        }
    }
}

/**
 * The first top level field with each name, as gqlparser's `retrieveTopFieldNames`. It enters each fragment one time.
 * As in gqlparser, a spread of an unknown fragment ends the selection set that has the spread.
 */
private fun topFields(selectionSet: List<Selection>): List<Field> {
    val fields = ArrayList<Field>()
    val entered = HashSet<String>()
    fun walk(selections: List<Selection>) {
        for (selection in selections) when (selection) {
            is Field -> fields += selection
            is InlineFragment -> walk(selection.selectionSet)
            is FragmentSpread -> {
                val fragment = selection.definition ?: return
                if (entered.add(fragment.name)) walk(fragment.selectionSet)
            }
        }
    }
    walk(selectionSet)
    return fields.distinctBy { it.name }
}
