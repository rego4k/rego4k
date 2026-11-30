package rego4k.ast.sources

/**
 * The part of the source text of a module that a node comes from: the characters from [start] to [end] (exclusive).
 * The span does not include the whitespace and the comments around the node.
 *
 * ```rego
 * package app                     # the package declaration: Span(0, 11)
 *
 * allow if input.admin            # this rule: Span(13, 33)
 * ```
 */
data class Span(val start: Int, val end: Int)
