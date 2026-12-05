package rego4k.stdlib.globs

import rego4k.types.ScalarType
import rego4k.types.Type
import rego4k.builtins.*
import rego4k.values.*
import rego4k.stdlib.patterns.PatternCache
import rego4k.stdlib.strings.withBytes

/** The glob builtins: `glob.match` and `glob.quote_meta`. */
object Globs {
    private val cache = PatternCache<Pair<Str, Set<Int>>, GlobPattern>()

    /** The delimiters of `glob.match`. Each one must be one rune. An empty array gives `.`, and null gives no delimiter. */
    private fun delimiters(arg: Value): Set<Int> = when (arg) {
        is Null -> emptySet()
        is Arr -> arg.items.map { item ->
            val runes = ((item as? Str) ?: throw elementError(2, arg, item, "string")).value.codePoints().toArray()
            runes.singleOrNull() ?: throw elementError(2, arg, item, "rune")
        }.toSet().ifEmpty { setOf('.'.code) }
        else -> throw typeError(2, arg, "array", "null")
    }

    val all = listOf(
        Builtin.Pure("glob.match", Type.function("pattern" to ScalarType.STRING, "delimiters" to Type.anyOf(ScalarType.NULL, Type.arrayOf(ScalarType.STRING)), "match" to ScalarType.STRING, result = "result" to ScalarType.BOOLEAN), description = "Parses and matches strings against the glob notation. Not to be confused with `regex.globs_match`.") { args ->
            val pattern = args.strValue(0)
            val delimiters = delimiters(args[1])
            // OPA checks the type of the match before it compiles the pattern.
            val match = args.strValue(2)
            Bool(cache.getOrCompile(pattern to delimiters) { GlobPattern(pattern, delimiters) }.matches(match))
        },
        Builtin.Pure("glob.quote_meta", Type.function("pattern" to ScalarType.STRING, result = "output" to ScalarType.STRING), description = "Returns a string which represents a version of the pattern where all asterisks have been escaped.") { args ->
            // Go's `glob.QuoteMeta` escapes bytes, so it keeps a byte that is not UTF-8.
            val s = args.strValue(0)
            withBytes(listOf(s)) {
                val sb = StringBuilder()
                for (c in text(s)) { if (c in "*?\\[]{}") sb.append('\\'); sb.append(c) }
                str(sb.toString())
            }
        },
    )
}
