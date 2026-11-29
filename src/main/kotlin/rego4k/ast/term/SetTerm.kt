package rego4k.ast.term

/**
 * A set literal: unordered, with duplicates removed when evaluated.
 *
 * ```rego
 * {1, 2, x}               # SetTerm([Scalar(1), Scalar(2), Var("x")])
 * set()                   # the empty set: SetTerm([])  (`{}` is the empty object)
 * ```
 */
data class SetTerm(val items: List<Term>) : Term
