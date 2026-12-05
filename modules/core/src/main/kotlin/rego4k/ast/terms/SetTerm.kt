package rego4k.ast.terms

import rego4k.ast.sources.Location
import rego4k.ast.traversals.equalNodes

/**
 * A set literal. It has no order. When the evaluator evaluates it, the evaluator removes duplicates.
 *
 * ```rego
 * {1, 2, x}               # SetTerm([1, 2, x])
 * set()                   # SetTerm([]): the empty set (`{}` is the empty object)
 * ```
 */
data class SetTerm @JvmOverloads constructor(val items: List<Term>, override val location: Location? = null) : Term {
    private val hash = items.hashCode() // The parts computed their hashes when they were made, so this needs no recursion.

    /** See [Term.isPattern]. The parts computed it when they were made, so this needs no recursion. */
    val isPattern = items.all { it.isPattern }

    override fun equals(other: Any?) = other is SetTerm && equalNodes(this, other)
    override fun hashCode() = hash
}
