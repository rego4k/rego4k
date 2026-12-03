package rego4k.stdlib.graphql.validation.rules.fragments

import rego4k.stdlib.graphql.ast.Definition
import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.schema.Schema
import rego4k.stdlib.graphql.validation.Rule
import rego4k.optins.Rego4kVolatile

/** A fragment must be possible: its type and the parent type must have a possible type in common. */
@Rego4kVolatile val PossibleFragmentSpreads = Rule("PossibleFragmentSpreads") { events, report ->
    events.inlineFragment.add { walker, inlineFragment ->
        val parent = inlineFragment.objectDefinition
        if (parent != null && isImpossible(walker.schema, parent, inlineFragment.typeCondition)) {
            report(GraphQLError(
                "Fragment cannot be spread here as objects of type \"${parent.name}\" can never be of type \"${inlineFragment.typeCondition}\".",
                inlineFragment.position,
            ))
        }
    }
    events.fragmentSpread.add { walker, spread ->
        val fragment = spread.definition ?: return@add
        val parent = spread.objectDefinition
        if (parent != null && isImpossible(walker.schema, parent, fragment.typeCondition)) {
            report(GraphQLError(
                "Fragment \"${spread.name}\" cannot be spread here as objects of type \"${parent.name}\" can never be of type \"${fragment.typeCondition}\".",
                spread.position,
            ))
        }
    }
}

/**
 * Tells if no possible type of the fragment type [typeCondition] is a possible type of the [parent].
 * Unknown types and types that are not composite give false, because other rules report them.
 */
private fun isImpossible(schema: Schema, parent: Definition, typeCondition: String): Boolean {
    val parentTypes = when (parent.kind) {
        "OBJECT" -> listOf(parent)
        "INTERFACE", "UNION" -> schema.possibleTypes(parent.name)
        else -> return false
    }
    val fragmentType = schema.types[typeCondition]
    if (fragmentType == null || !fragmentType.isCompositeType) return false
    return schema.possibleTypes(fragmentType.name).none { f -> parentTypes.any { it.name == f.name } }
}
