package rego4k.ast.term

/**
 * An array literal, whose items may be any terms.
 *
 * ```rego
 * []                      # ArrayTerm([])
 * [1, "a", x]             # ArrayTerm([1, "a", x])
 * [a, b] := split(s, "/") # assign(ArrayTerm([a, b]), split(s, "/")): a pattern, unified with a two-element array
 * ```
 */
data class ArrayTerm(val items: List<Term>) : Term
