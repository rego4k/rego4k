package rego4k.stdlib.patterns

import rego4k.optins.Rego4kVolatile
import java.util.concurrent.ConcurrentHashMap

/**
 * Keeps compiled patterns for the next call, for example the regexes of `regex.match`. As in OPA, it keeps at most about
 * [MAX_SIZE] patterns, because a policy can get its patterns from the input. If it is full, it removes one of them.
 */
@Rego4kVolatile class PatternCache<K : Any, V : Any> {
    private val compiled = ConcurrentHashMap<K, V>()

    val size: Int get() = compiled.size

    /** The compiled [pattern]. If the cache does not have it, [compile] makes it. */
    fun getOrCompile(pattern: K, compile: () -> V): V = compiled[pattern] ?: compile().also {
        if (compiled.size >= MAX_SIZE) compiled.keys.firstOrNull()?.let(compiled::remove)
        compiled[pattern] = it
    }

    companion object {
        const val MAX_SIZE = 100
    }
}
