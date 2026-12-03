package rego4k.stdlib.graphql.ast

import rego4k.optins.Rego4kVolatile

/**
 * An item of a selection set. The validation walker sets the `var` properties of each selection, as gqlparser does.
 * The walker visits the selections of a fragment again for each operation, so a property can keep a value of an earlier visit.
 */
@Rego4kVolatile sealed interface Selection

/** A field. The parser sets [alias] to the name if the field has no alias. [objectDefinition] is the type that has the field. */
@Rego4kVolatile class Field(
    val alias: String, val name: String, val arguments: List<Argument>, val directives: List<Directive>,
    val selectionSet: List<Selection>, val position: Position? = null,
) : Selection {
    var definition: FieldDefinition? = null
    var objectDefinition: Definition? = null

    /** The name of the field in the response. */
    val responseName: String get() = alias.ifEmpty { name }
}

/** A fragment spread, for example `...F`. */
@Rego4kVolatile class FragmentSpread(val name: String, val directives: List<Directive>, val position: Position? = null) : Selection {
    var definition: FragmentDefinition? = null
    var objectDefinition: Definition? = null
}

/** An inline fragment, for example `... on Dog { name }`. The [typeCondition] can be empty. */
@Rego4kVolatile class InlineFragment(
    val typeCondition: String, val directives: List<Directive>, val selectionSet: List<Selection>, val position: Position? = null,
) : Selection {
    var objectDefinition: Definition? = null
}
