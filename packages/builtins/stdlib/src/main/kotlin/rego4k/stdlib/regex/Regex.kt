package rego4k.stdlib.regex

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.values.*

/**
 * The `regex.*` builtins that compile a regex (`regex.go` in OPA). They compile with the engine of [RegexCache].
 * [GlobsMatch] has `regex.globs_match`, which does not compile a regex.
 */
internal object Regex {
    fun all(regexes: RegexCache) = listOf(
        Builtin("regex.match", Type.function(ScalarType.STRING, ScalarType.STRING, result = ScalarType.BOOLEAN)) { args ->
            Bool(regexes.compile(args.str(0)).find(args.str(1), 0) != null)
        },
        Builtin("regex.is_valid", Type.function(ScalarType.STRING, result = ScalarType.BOOLEAN)) { args ->
            val s = args[0] as? Str ?: return@Builtin Bool.FALSE
            Bool(try { regexes.compile(s.value); true } catch (e: BuiltinException) { false })
        },
        Builtin("regex.split", Type.function(ScalarType.STRING, ScalarType.STRING, result = Type.arrayOf(ScalarType.STRING))) { args ->
            Arr(regexes.compile(args.str(0)).split(args.str(0), args.str(1)).map { Str(it) })
        },
        Builtin("regex.find_n", Type.function(ScalarType.STRING, ScalarType.STRING, ScalarType.NUMBER, result = Type.arrayOf(ScalarType.STRING))) { args ->
            val input = args.str(1)
            Arr(regexes.compile(args.str(0)).findAll(input, args.int(2)).map { Str(input.substring(it[0], it[1])) })
        },
        Builtin("regex.find_all_string_submatch_n", Type.function(ScalarType.STRING, ScalarType.STRING, ScalarType.NUMBER, result = Type.arrayOf(Type.arrayOf(ScalarType.STRING)))) { args ->
            val input = args.str(1)
            Arr(regexes.compile(args.str(0)).findAll(input, args.int(2)).map { match ->
                Arr((0 until match.size / 2).map { g -> Str(if (match[2 * g] < 0) "" else input.substring(match[2 * g], match[2 * g + 1])) })
            })
        },
        Builtin("regex.replace", Type.function(ScalarType.STRING, ScalarType.STRING, ScalarType.STRING, result = ScalarType.STRING)) { args ->
            Str(regexes.compile(args.str(1)).replaceAll(args.str(0), args.str(2)))
        },
        Builtin("regex.template_match", Type.function(ScalarType.STRING, ScalarType.STRING, ScalarType.STRING, ScalarType.STRING, result = ScalarType.BOOLEAN)) { args ->
            val pattern = args.str(0)
            val match = args.str(1)
            val start = args.str(2)
            val end = args.str(3)
            // OPA counts UTF-8 bytes. Its message for the end delimiter gives the length of the start delimiter.
            val startLength = start.toByteArray().size
            if (startLength != 1) throw BuiltinException("start delimiter has to be exactly one character long but is $startLength long")
            if (end.toByteArray().size != 1) throw BuiltinException("end delimiter has to be exactly one character long but is $startLength long")
            Bool(regexes.compile(RegexTemplate.pattern(regexes, pattern, start[0], end[0])).find(match, 0) != null)
        },
    )
}
