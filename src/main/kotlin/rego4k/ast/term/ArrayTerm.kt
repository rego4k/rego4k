package rego4k.ast.term

/**
 * An array literal, whose items may be any terms.
 *
 * ```rego
 * []                      # ArrayTerm([])
 * [1, "a", x]             # ArrayTerm([Scalar(1), Scalar("a"), Var("x")])
 * [a, b] := split(s, "/") # as a pattern: unifies with a two-element array
 * ```
 */
data class ArrayTerm(val items: List<Term>) : Term
