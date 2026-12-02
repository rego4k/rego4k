package rego4k.caches

import rego4k.compiler.compiled.CompiledPolicy
import rego4k.evaluator.rules.RuleIndexes
import java.time.Instant
import java.time.InstantSource

/**
 * A compiled policy in a [RegoCache], with its rule indexes, its estimated size and the time of its last use.
 * The cache evicts the policy with the earliest [lastUse] first.
 *
 * A use is an evaluation of a query ([used] from `Prepared.result`), or a compile that gives this policy. A compile
 * counts, so that the cache does not evict a policy that a caller just got and did not evaluate yet.
 */
internal class CachedPolicy(val compiled: CompiledPolicy, private val clock: InstantSource) {
    val ruleIndexes = RuleIndexes(compiled.root)

    /** The estimated retained size in bytes. See [estimatedBytes]. */
    val bytes = compiled.estimatedBytes()

    /** The time of the last use. Many threads can use the policy, so the field is volatile. */
    @Volatile
    var lastUse: Instant = clock.instant()
        private set

    fun used() {
        lastUse = clock.instant()
    }
}
