package rego4k.stdlib.graphql.validation.rules.fields

import rego4k.stdlib.graphql.errors.GraphQLError
import rego4k.stdlib.graphql.validation.Rule
import rego4k.optins.Rego4kVolatile

/** A field of a scalar or an enum type must not have a selection set. A field of a different type must have one. */
@Rego4kVolatile val ScalarLeafs = Rule("ScalarLeafs") { events, report ->
    events.field.add { walker, field ->
        val def = field.definition ?: return@add
        val fieldType = walker.schema.types[def.type.name] ?: return@add
        if (fieldType.isLeafType && field.selectionSet.isNotEmpty()) {
            report(GraphQLError("Field \"${field.name}\" must not have a selection since type \"${fieldType.name}\" has no subfields.", field.position))
        }
        if (!fieldType.isLeafType && field.selectionSet.isEmpty()) {
            report(GraphQLError("Field \"${field.name}\" of type \"${def.type}\" must have a selection of subfields. Did you mean \"${field.name} { ... }\"?", field.position))
        }
    }
}
