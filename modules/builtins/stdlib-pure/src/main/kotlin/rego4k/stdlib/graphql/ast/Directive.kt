package rego4k.stdlib.graphql.ast

import rego4k.optins.Rego4kVolatile

/** The places where a directive can occur. The names are the names in GraphQL text. */
@Rego4kVolatile enum class DirectiveLocation {
    QUERY, MUTATION, SUBSCRIPTION, FIELD, FRAGMENT_DEFINITION, FRAGMENT_SPREAD, INLINE_FRAGMENT, VARIABLE_DEFINITION,
    SCHEMA, SCALAR, OBJECT, FIELD_DEFINITION, ARGUMENT_DEFINITION, INTERFACE, UNION, ENUM, ENUM_VALUE, INPUT_OBJECT,
    INPUT_FIELD_DEFINITION, DIRECTIVE_DEFINITION,
}

/** An argument of a field or of a directive, for example `id: 4`. */
@Rego4kVolatile class Argument(val name: String, val value: Value, val position: Position? = null)

/** A directive, for example `@include(if: $x)`. The validation walker sets the `var` properties. */
@Rego4kVolatile class Directive(val name: String, val arguments: List<Argument>, val position: Position? = null) {
    var definition: DirectiveDefinition? = null
    lateinit var location: DirectiveLocation
}
