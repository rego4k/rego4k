package rego4k.caches

import rego4k.compiler.compiled.CompiledPolicy
import rego4k.evaluator.rules.RuleIndexes

/**
 * A compiled policy as a [RegoCache] gives it, with its rule indexes. All the queries of the policy share the indexes.
 *
 * An evaluation of a query on the policy calls [used]. Then [onUse] tells the cache of the use, for example so that it
 * does not evict a policy that the application uses (see `LruCache`). A policy that no cache keeps does nothing.
 */
class CachedPolicy @JvmOverloads constructor(
    val compiled: CompiledPolicy,
    private val onUse: () -> Unit = {}
) {
    val ruleIndexes = RuleIndexes(compiled.root)

    /** Records an evaluation of a query on the policy. */
    fun used() = onUse()
}
