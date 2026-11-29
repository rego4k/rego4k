package rego4k.ast.term

/**
 * A set literal: unordered, with duplicates removed when evaluated.
 *
 * ```rego
 * {1, 2, x}               # SetTerm([1, 2, x])
 * set()                   # SetTerm([]): the empty set (`{}` is the empty object)
 * ```
 */
data class SetTerm(val items: List<Term>) : Term
