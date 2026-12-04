package rego4k.stdlib.regex

import rego4k.builtins.BuiltinException
import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException

/**
 * A regex engine for `Builtins.stdlib.pure(JavaRegexEngine)`: `java.util.regex`. It needs no dependency, but it is not RE2,
 * the engine of OPA. For OPA's regex behaviour, use `Re2Engine` of the module `rego4k-builtins-re2`. The differences:
 * - It backtracks. Thus a pattern such as `^(.*a){12}$` can take exponential time.
 * - Its syntax is different. For example, it accepts `(?=a)` and `\1`, and it rejects `[[:alpha:]]` and `a{,3}`.
 * - Some semantics are different. For example, `$` also matches before a final `\n`, and `\s` does not match `\v`.
 *
 * It accepts Go's `(?P<name>...)`. Its `.`, `^` and `$` use only `\n` as a line terminator, and `(?i)` folds
 * Unicode case, as in Go.
 */
object JavaRegexEngine : RegexEngine {
    override fun compile(pattern: String): CompiledRegex {
        val compiled = try {
            Pattern.compile(pattern.replace("(?P<", "(?<"), Pattern.UNIX_LINES or Pattern.UNICODE_CASE)
        } catch (e: PatternSyntaxException) {
            throw BuiltinException("error parsing regexp: ${e.description}: `$pattern`")
        }
        return JavaRegex(compiled)
    }

    private class JavaRegex(private val pattern: Pattern) : CompiledRegex {
        override val groupNames: List<String> = run {
            val names = pattern.namedGroups().entries.associate { (name, group) -> group to name }
            (0..pattern.matcher("").groupCount()).map { names[it] ?: "" }
        }

        override fun find(input: String, from: Int): IntArray? {
            val m = pattern.matcher(input)
            if (!m.find(from)) return null
            return IntArray(2 * groupNames.size) { if (it % 2 == 0) m.start(it / 2) else m.end(it / 2) }
        }
    }
}
