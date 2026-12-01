package rego4k.ast.terms

import rego4k.ast.sources.Location

/**
 * A set literal. It has no order. When the evaluator evaluates it, the evaluator removes duplicates.
 *
 * ```rego
 * {1, 2, x}               # SetTerm([1, 2, x])
 * set()                   # SetTerm([]): the empty set (`{}` is the empty object)
 * ```
 */
data class SetTerm(val items: List<Term>, override val location: Location? = null) : Term {
    override fun equals(other: Any?) = other is SetTerm && other.items == items
    override fun hashCode() = items.hashCode()
}
