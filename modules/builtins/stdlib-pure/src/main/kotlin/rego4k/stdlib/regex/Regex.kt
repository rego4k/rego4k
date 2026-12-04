package rego4k.stdlib.regex

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.values.*
import rego4k.stdlib.codepoints.textRange
import rego4k.optins.Rego4kVolatile

/**
 * The `regex.*` builtins that compile a regex (`regex.go` in OPA). They compile with the engine of [RegexCache].
 * [GlobsMatch] has `regex.globs_match`, which does not compile a regex.
 * As in OPA, each builtin reads all its operands before it compiles the pattern. Thus an operand type error comes first.
 */
@Rego4kVolatile object Regex {
    fun all(regexes: RegexCache) = listOf(
        Builtin.Pure("regex.match", Type.function("pattern" to ScalarType.STRING, "value" to ScalarType.STRING, result = "result" to ScalarType.BOOLEAN), description = "Matches a string against a regular expression.") { args ->
            val pattern = args.strValue(0)
            val value = args.str(1)
            Bool(regexes.compile(pattern).find(value, 0) != null)
        },
        Builtin.Pure("regex.is_valid", Type.function("pattern" to ScalarType.STRING, result = "result" to ScalarType.BOOLEAN), description = "Checks if a string is a valid regular expression: the detailed syntax for patterns is defined by https://github.com/google/re2/wiki/Syntax.") { args ->
            val s = args[0] as? Str ?: return@Pure Bool.FALSE
            Bool(try { regexes.compile(s); true } catch (e: BuiltinException) { false })
        },
        Builtin.Pure("regex.split", Type.function("pattern" to ScalarType.STRING, "value" to ScalarType.STRING, result = "output" to Type.arrayOf(ScalarType.STRING)), description = "Splits the input string by the occurrences of the given pattern.") { args ->
            val pattern = args.strValue(0)
            val value = args.strValue(1)
            Arr(regexes.compile(pattern).split(args.str(0), value))
        },
        Builtin.Pure("regex.find_n", Type.function("pattern" to ScalarType.STRING, "value" to ScalarType.STRING, "number" to ScalarType.NUMBER, result = "output" to Type.arrayOf(ScalarType.STRING)), description = "Returns the specified number of matches when matching the input against the pattern.") { args ->
            val pattern = args.strValue(0)
            val input = args.strValue(1)
            val n = args.int(2)
            Arr(regexes.compile(pattern).findAll(input.value, n).map { input.textRange(it[0], it[1]) })
        },
        Builtin.Pure("regex.find_all_string_submatch_n", Type.function("pattern" to ScalarType.STRING, "value" to ScalarType.STRING, "number" to ScalarType.NUMBER, result = "output" to Type.arrayOf(Type.arrayOf(ScalarType.STRING))), description = "Returns all successive matches of the expression.") { args ->
            val pattern = args.strValue(0)
            val input = args.strValue(1)
            val n = args.int(2)
            Arr(regexes.compile(pattern).findAll(input.value, n).map { match ->
                Arr((0 until match.size / 2).map { g -> if (match[2 * g] < 0) Str("") else input.textRange(match[2 * g], match[2 * g + 1]) })
            })
        },
        Builtin.Pure("regex.replace", Type.function("s" to ScalarType.STRING, "pattern" to ScalarType.STRING, "value" to ScalarType.STRING, result = "output" to ScalarType.STRING), description = "Find and replaces the text using the regular expression pattern.") { args ->
            val s = args.strValue(0)
            val pattern = args.strValue(1)
            val value = args.strValue(2)
            regexes.compile(pattern).replaceAll(s, value)
        },
        Builtin.Pure("regex.template_match", Type.function("template" to ScalarType.STRING, "value" to ScalarType.STRING, "delimiter_start" to ScalarType.STRING, "delimiter_end" to ScalarType.STRING, result = "result" to ScalarType.BOOLEAN), description = "Matches a string against a pattern, where the pattern may be glob-like") { args ->
            val template = args.strValue(0)
            val match = args.str(1)
            // OPA counts bytes. Its message for the end delimiter gives the length of the start delimiter.
            val start = args.bytes(2)
            val end = args.bytes(3)
            if (start.size != 1) throw BuiltinException("start delimiter has to be exactly one character long but is ${start.size} long")
            if (end.size != 1) throw BuiltinException("end delimiter has to be exactly one character long but is ${start.size} long")
            Bool(regexes.compile(RegexTemplate.pattern(regexes, template, start[0], end[0])).find(match, 0) != null)
        },
    )
}
