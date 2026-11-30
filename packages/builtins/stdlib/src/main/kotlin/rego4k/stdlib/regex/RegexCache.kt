package rego4k.stdlib.regex

import java.util.concurrent.ConcurrentHashMap

/** Compiles patterns with an [engine], and keeps each compiled pattern for the next call, as OPA does. */
internal class RegexCache(private val engine: RegexEngine) {
    private val compiled = ConcurrentHashMap<String, CompiledRegex>()

    fun compile(pattern: String): CompiledRegex = compiled.getOrPut(pattern) { engine.compile(pattern) }
}
