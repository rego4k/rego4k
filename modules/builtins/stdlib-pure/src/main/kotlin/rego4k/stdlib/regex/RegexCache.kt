package rego4k.stdlib.regex

import rego4k.builtins.BuiltinException
import rego4k.stdlib.patterns.PatternCache
import rego4k.values.Str
import rego4k.optins.Rego4kVolatile

/** Compiles patterns with an [engine], and keeps compiled patterns for the next call (see [PatternCache]). */
@Rego4kVolatile class RegexCache(private val engine: RegexEngine) {
    private val compiled = PatternCache<String, CompiledRegex>()

    fun compile(pattern: String): CompiledRegex = compiled.getOrCompile(pattern) { engine.compile(pattern) }

    /**
     * Compiles the text of [pattern]. As Go's `regexp` does, it rejects a pattern whose bytes are not UTF-8. The
     * message shows the pattern from the first byte that is not UTF-8.
     */
    fun compile(pattern: Str): CompiledRegex {
        if (pattern.isValidUtf8) return compile(pattern.value)
        val rest = StringBuilder()
        pattern.forEachRune(onRune = { if (rest.isNotEmpty()) rest.appendCodePoint(it) }, onInvalidByte = { rest.append('\uFFFD') })
        throw BuiltinException("error parsing regexp: invalid UTF-8: `$rest`")
    }
}
