package rego4k.ast.terms

import rego4k.ast.sources.Location

/**
 * An array literal. Its items can be any terms.
 *
 * ```rego
 * []                      # ArrayTerm([])
 * [1, "a", x]             # ArrayTerm([1, "a", x])
 * [a, b] := split(s, "/") # assign(ArrayTerm([a, b]), split(s, "/")): a pattern, unified with a two-element array
 * ```
 */
data class ArrayTerm(val items: List<Term>, override val location: Location? = null) : Term {
    override fun equals(other: Any?) = other is ArrayTerm && other.items == items
    override fun hashCode() = items.hashCode()
}
