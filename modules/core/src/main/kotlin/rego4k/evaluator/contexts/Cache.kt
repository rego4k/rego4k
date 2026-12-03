package rego4k.evaluator.contexts

import rego4k.optins.Rego4kVolatile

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
@Rego4kVolatile class Cache<K, V : Any> {
    private val values = HashMap<K, Any>()

    /** The cached result for [key]. If there is no result, calls [compute] and caches the result, also if it is null. */
    inline fun getOrCompute(key: K, compute: () -> V?): V? {
        if (key in this) return this[key]
        val v = compute()
        put(key, v)
        return v
    }

    /** Returns true if the cache has a result for [key], also if the result is undefined. */
    operator fun contains(key: K) = values.containsKey(key)

    /** The cached result for [key], or null if it is undefined or not in the cache. */
    @Suppress("UNCHECKED_CAST") // Each value in the map is a V, or Undefined.
    operator fun get(key: K): V? = values[key]?.let { if (it === Undefined) null else it as V }

    /** Caches the result [v] for [key]. Null is an undefined result. */
    fun put(key: K, v: V?) {
        values[key] = v ?: Undefined
    }

    /** The marker for an undefined result. */
    private object Undefined
}
