package rego4k.ast.terms

import rego4k.ast.sources.Location
import rego4k.ast.traversals.equalNodes

/**
 * An object literal. Its keys can be any terms, not only strings.
 *
 * ```rego
 * {}                              # ObjectTerm([])
 * {"user": u, "admin": true}      # ObjectTerm([("user", u), ("admin", true)])
 * {1: "one", [1, 2]: "pair"}      # ObjectTerm([(1, "one"), (ArrayTerm([1, 2]), "pair")]): keys needn't be strings
 * ```
 */
data class ObjectTerm @JvmOverloads constructor(val entries: List<Pair<Term, Term>>, override val location: Location? = null) : Term {
    private val hash = entries.hashCode() // The parts computed their hashes when they were made, so this needs no recursion.

    /** See [Term.isPattern]. The parts computed it when they were made, so this needs no recursion. */
    val isPattern = entries.all { (k, v) -> k.isPattern && v.isPattern }

    override fun equals(other: Any?) = other is ObjectTerm && equalNodes(this, other)
    override fun hashCode() = hash
}
