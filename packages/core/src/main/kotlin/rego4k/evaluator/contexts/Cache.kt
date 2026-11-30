package rego4k.evaluator.contexts

/**
 * A memo that also remembers an undefined result. A [HashMap] cannot do this with `getOrPut`,
 * because null means "not computed". Thus an undefined rule would be computed again at each reference.
 *
 * ```rego
 * p if false
 * q if { not p; not p }
 * # The first `not p` computes p. The result is undefined, and the cache records it.
 * # The second `not p` finds the undefined result in the cache, and does not compute p again.
 * ```
 */
internal class Cache<K, V : Any> {
    private val values = HashMap<K, Any>()

    /** The cached result for [key]. If there is no result, calls [compute] and caches the result, also if it is null. */
    @Suppress("UNCHECKED_CAST") // Each value in the map is a V, or Undefined.
    fun getOrCompute(key: K, compute: () -> V?): V? {
        values[key]?.let { return if (it === Undefined) null else it as V }
        val v = compute()
        values[key] = v ?: Undefined
        return v
    }

    /** The marker for an undefined result. */
    private object Undefined
}
