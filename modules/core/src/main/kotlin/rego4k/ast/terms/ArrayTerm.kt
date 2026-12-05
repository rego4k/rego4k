package rego4k.ast.terms

import rego4k.ast.sources.Location
import rego4k.ast.traversals.equalNodes

/**
 * An array literal. Its items can be any terms.
 *
 * ```rego
 * []                      # ArrayTerm([])
 * [1, "a", x]             # ArrayTerm([1, "a", x])
 * [a, b] := split(s, "/") # assign(ArrayTerm([a, b]), split(s, "/")): a pattern, unified with a two-element array
 * ```
 */
data class ArrayTerm @JvmOverloads constructor(val items: List<Term>, override val location: Location? = null) : Term {
    private val hash = items.hashCode() // The parts computed their hashes when they were made, so this needs no recursion.

    /** See [Term.isPattern]. The parts computed it when they were made, so this needs no recursion. */
    val isPattern = items.all { it.isPattern }

    override fun equals(other: Any?) = other is ArrayTerm && equalNodes(this, other)
    override fun hashCode() = hash
}
