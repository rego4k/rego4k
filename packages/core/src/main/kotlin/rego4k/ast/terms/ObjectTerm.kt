package rego4k.ast.terms

import rego4k.ast.sources.Location

/**
 * An object literal. Its keys can be any terms, not only strings.
 *
 * ```rego
 * {}                              # ObjectTerm([])
 * {"user": u, "admin": true}      # ObjectTerm([("user", u), ("admin", true)])
 * {1: "one", [1, 2]: "pair"}      # ObjectTerm([(1, "one"), (ArrayTerm([1, 2]), "pair")]): keys needn't be strings
 * ```
 */
data class ObjectTerm(val entries: List<Pair<Term, Term>>, override val location: Location? = null) : Term {
    override fun equals(other: Any?) = other is ObjectTerm && other.entries == entries
    override fun hashCode() = entries.hashCode()
}
