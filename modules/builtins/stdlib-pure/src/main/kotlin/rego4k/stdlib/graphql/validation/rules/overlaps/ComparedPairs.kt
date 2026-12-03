package rego4k.stdlib.graphql.validation.rules.overlaps

import rego4k.optins.Rego4kVolatile

/**
 * The pairs that the [ConflictFinder] compared, with the mutual exclusion of each comparison, as gqlparser's `orderedPairSet`.
 * A comparison without mutual exclusion also covers a comparison with it, but not the opposite.
 */
@Rego4kVolatile class ComparedPairs<A, B> {
    private val data = HashMap<A, HashMap<B, Boolean>>()

    fun add(a: A, b: B, areMutuallyExclusive: Boolean) { data.getOrPut(a) { HashMap() }[b] = areMutuallyExclusive }

    fun has(a: A, b: B, areMutuallyExclusive: Boolean): Boolean {
        val result = data[a]?.get(b) ?: return false
        return areMutuallyExclusive || !result
    }
}
