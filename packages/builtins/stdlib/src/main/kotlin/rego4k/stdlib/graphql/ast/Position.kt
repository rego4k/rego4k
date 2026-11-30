package rego4k.stdlib.graphql.ast

/**
 * The position of a node in the GraphQL text, as gqlparser gives it.
 * A node that comes from an AST object has no position, because OPA removes the positions from the AST objects.
 */
internal data class Position(val line: Int, val column: Int)
