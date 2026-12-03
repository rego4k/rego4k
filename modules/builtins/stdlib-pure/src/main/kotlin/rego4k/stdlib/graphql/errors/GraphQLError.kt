package rego4k.stdlib.graphql.errors

import rego4k.stdlib.graphql.ast.Position
import rego4k.optins.Rego4kVolatile

/** An error of the parser, the schema or the validation, as gqlparser's `gqlerror.Error`. */
@Rego4kVolatile class GraphQLError(val message: String, val locations: List<Position>) {
    constructor(message: String, vararg positions: Position?) : this(message, positions.filterNotNull())

    /**
     * The text of gqlparser's `Error()`: `<source>:<line>:<column>: <message>`, or `input: <message>` without a location.
     * The source is the name of the source of the first location.
     */
    override fun toString(): String =
        (locations.firstOrNull()?.let { "${it.source.errorName}:${it.line}:${it.column}" } ?: "input") + ": " + message
}

/** The text of gqlparser's `gqlerror.List.Error()`: the text of each error, each with a newline. */
@Rego4kVolatile fun List<GraphQLError>.text(): String = joinToString("") { "$it\n" }

/** The parser and the schema loader stop at the first error. */
@Rego4kVolatile class GraphQLException(val error: GraphQLError) : RuntimeException(error.toString())
