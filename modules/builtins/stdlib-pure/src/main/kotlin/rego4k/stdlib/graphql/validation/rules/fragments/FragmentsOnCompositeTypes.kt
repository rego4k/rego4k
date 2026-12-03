package rego4k.stdlib.graphql.validation.rules.fragments

import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.validation.Rule
import rego4k.optins.Rego4kVolatile

/** The type condition of a fragment must be an object, an interface or a union. */
@Rego4kVolatile val FragmentsOnCompositeTypes = Rule("FragmentsOnCompositeTypes") { events, report ->
    events.inlineFragment.add { walker, inlineFragment ->
        val fragmentType = walker.schema.types[inlineFragment.typeCondition]
        if (fragmentType == null || fragmentType.isCompositeType) return@add
        report(GraphQLError("Fragment cannot condition on non composite type \"${inlineFragment.typeCondition}\".", inlineFragment.position))
    }
    events.fragment.add { _, fragment ->
        val def = fragment.definition
        if (def == null || fragment.typeCondition == "" || def.isCompositeType) return@add
        report(GraphQLError("Fragment \"${fragment.name}\" cannot condition on non composite type \"${fragment.typeCondition}\".", fragment.position))
    }
}
