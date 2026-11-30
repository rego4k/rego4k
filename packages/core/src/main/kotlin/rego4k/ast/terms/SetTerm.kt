package rego4k.ast.terms

/**
 * A set literal. It has no order. When the evaluator evaluates it, the evaluator removes duplicates.
 *
 * ```rego
 * {1, 2, x}               # SetTerm([1, 2, x])
 * set()                   # SetTerm([]): the empty set (`{}` is the empty object)
 * ```
 */
data class SetTerm(val items: List<Term>) : Term
