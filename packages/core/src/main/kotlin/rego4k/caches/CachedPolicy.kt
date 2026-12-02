package rego4k.caches

import rego4k.compiler.compiled.CompiledPolicy
import rego4k.evaluator.rules.RuleIndexes

/**
 * A compiled policy in a [RegoCache], with its rule indexes, its estimated size and its last use.
 * The cache evicts the policy with the earliest [lastUse] first.
 *
 * A use is an evaluation of a query ([used] from `Prepared.result`), or a compile that gives this policy. A compile
 * counts, so that the cache does not evict a policy that a caller just got and did not evaluate yet.
 */
internal class CachedPolicy(val compiled: CompiledPolicy, private val cache: RegoCache) {
    val ruleIndexes = RuleIndexes(compiled.root)

    /** The estimated retained size in bytes. See [estimatedBytes]. */
    val bytes = compiled.estimatedBytes()

    /** The last use, or null before the cache adds the policy. The lock of the [cache] guards it. */
    var lastUse: Use? = null

    fun used() = cache.used(this)
}
