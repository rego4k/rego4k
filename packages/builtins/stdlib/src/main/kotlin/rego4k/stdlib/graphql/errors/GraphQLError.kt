package rego4k.stdlib.graphql.errors

import rego4k.stdlib.graphql.ast.Position

/** An error of the parser, the schema or the validation, as gqlparser's `gqlerror.Error`. */
internal class GraphQLError(val message: String, val locations: List<Position>) {
    constructor(message: String, vararg positions: Position?) : this(message, positions.filterNotNull())

    /** The text of gqlparser's `Error()`: `input:<line>:<column>: <message>`, or `input: <message>` without a location. */
    override fun toString(): String = "input" + (locations.firstOrNull()?.let { ":${it.line}:${it.column}" } ?: "") + ": " + message
}

/** The text of gqlparser's `gqlerror.List.Error()`: the text of each error, each with a newline. */
internal fun List<GraphQLError>.text(): String = joinToString("") { "$it\n" }

/** The parser and the schema loader stop at the first error. */
internal class GraphQLException(val error: GraphQLError) : RuntimeException(error.toString())
