package rego4k.stdlib.regex

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.values.*
import rego4k.stdlib.codepoints.textRange

/**
 * The `regex.*` builtins that compile a regex (`regex.go` in OPA). They compile with the engine of [RegexCache].
 * [GlobsMatch] has `regex.globs_match`, which does not compile a regex.
 */
internal object Regex {
    fun all(regexes: RegexCache) = listOf(
        Builtin("regex.match", Type.function("pattern" to ScalarType.STRING, "value" to ScalarType.STRING, result = "result" to ScalarType.BOOLEAN)) { args ->
            Bool(regexes.compile(args.strValue(0)).find(args.str(1), 0) != null)
        },
        Builtin("regex.is_valid", Type.function("pattern" to ScalarType.STRING, result = "result" to ScalarType.BOOLEAN)) { args ->
            val s = args[0] as? Str ?: return@Builtin Bool.FALSE
            Bool(try { regexes.compile(s); true } catch (e: BuiltinException) { false })
        },
        Builtin("regex.split", Type.function("pattern" to ScalarType.STRING, "value" to ScalarType.STRING, result = "output" to Type.arrayOf(ScalarType.STRING))) { args ->
            Arr(regexes.compile(args.strValue(0)).split(args.str(0), args.strValue(1)))
        },
        Builtin("regex.find_n", Type.function("pattern" to ScalarType.STRING, "value" to ScalarType.STRING, "number" to ScalarType.NUMBER, result = "output" to Type.arrayOf(ScalarType.STRING))) { args ->
            val input = args.strValue(1)
            Arr(regexes.compile(args.strValue(0)).findAll(input.value, args.int(2)).map { input.textRange(it[0], it[1]) })
        },
        Builtin("regex.find_all_string_submatch_n", Type.function("pattern" to ScalarType.STRING, "value" to ScalarType.STRING, "number" to ScalarType.NUMBER, result = "output" to Type.arrayOf(Type.arrayOf(ScalarType.STRING)))) { args ->
            val input = args.strValue(1)
            Arr(regexes.compile(args.strValue(0)).findAll(input.value, args.int(2)).map { match ->
                Arr((0 until match.size / 2).map { g -> if (match[2 * g] < 0) Str("") else input.textRange(match[2 * g], match[2 * g + 1]) })
            })
        },
        Builtin("regex.replace", Type.function("s" to ScalarType.STRING, "pattern" to ScalarType.STRING, "value" to ScalarType.STRING, result = "output" to ScalarType.STRING)) { args ->
            regexes.compile(args.strValue(1)).replaceAll(args.strValue(0), args.strValue(2))
        },
        Builtin("regex.template_match", Type.function("template" to ScalarType.STRING, "value" to ScalarType.STRING, "delimiter_start" to ScalarType.STRING, "delimiter_end" to ScalarType.STRING, result = "result" to ScalarType.BOOLEAN)) { args ->
            val pattern = args.str(0)
            val match = args.str(1)
            // OPA counts bytes. Its message for the end delimiter gives the length of the start delimiter.
            val startLength = args.bytes(2).size
            if (startLength != 1) throw BuiltinException("start delimiter has to be exactly one character long but is $startLength long")
            if (args.bytes(3).size != 1) throw BuiltinException("end delimiter has to be exactly one character long but is $startLength long")
            Bool(regexes.compile(RegexTemplate.pattern(regexes, pattern, args.str(2)[0], args.str(3)[0])).find(match, 0) != null)
        },
    )
}
