package rego4k.re2

import com.google.re2j.Pattern
import com.google.re2j.PatternSyntaxException
import rego4k.builtins.BuiltinException
import rego4k.stdlib.regex.CompiledRegex
import rego4k.stdlib.regex.RegexEngine
import rego4k.optins.Rego4kVolatile

/**
 * The RE2 engine: re2j, a Java port of Go's `regexp` package. It matches in linear time.
 * Before re2j compiles a pattern, [GoParserLimits] applies the limits of Go's parser, which re2j does not have.
 *
 * re2j gives two error messages that are not Go's. Go's message always ends with the part of the pattern
 * in backticks, also when that part is empty. For an unexpected `)`, re2j reports a "stack underflow".
 */
object Re2Engine : RegexEngine {
    @OptIn(Rego4kVolatile::class)
    override fun compile(pattern: String): CompiledRegex {
        GoParserLimits.check(pattern)
        val compiled = try {
            Pattern.compile(pattern)
        } catch (e: PatternSyntaxException) {
            val message = if (e.pattern == "stack underflow") "unexpected ): `$pattern`" else "${e.description}: `${e.pattern}`"
            throw BuiltinException("error parsing regexp: $message")
        }
        return Re2Regex(compiled)
    }

    private class Re2Regex(private val pattern: Pattern) : CompiledRegex {
        override val groupNames: List<String> = run {
            val names = pattern.namedGroups().entries.associate { (name, group) -> group to name }
            (0..pattern.groupCount()).map { names[it] ?: "" }
        }

        override fun find(input: String, from: Int): IntArray? {
            val m = pattern.matcher(input)
            if (!m.find(from)) return null
            return IntArray(2 * groupNames.size) { if (it % 2 == 0) m.start(it / 2) else m.end(it / 2) }
        }
    }
}
