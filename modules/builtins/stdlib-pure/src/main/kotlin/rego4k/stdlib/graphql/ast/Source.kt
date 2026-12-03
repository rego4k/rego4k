package rego4k.stdlib.graphql.ast

import rego4k.optins.Rego4kVolatile

/**
 * A GraphQL text, as gqlparser's `ast.Source`. The [name] is in the errors. The parser makes the definitions of a [builtIn] source built-in.
 * OPA gives the text of the user without a name, so its errors have the name "input".
 */
@Rego4kVolatile class Source(val name: String, val input: String, val builtIn: Boolean) {
    /** The name of the source in the text of an error, as gqlparser's `Error.Error()`. */
    val errorName: String get() = name.ifEmpty { "input" }
}

/**
 * The position of a node in the GraphQL text of a [source], as gqlparser gives it.
 * A node that comes from an AST object has no position, because OPA removes the positions from the AST objects.
 */
@Rego4kVolatile class Position(val line: Int, val column: Int, val source: Source)
