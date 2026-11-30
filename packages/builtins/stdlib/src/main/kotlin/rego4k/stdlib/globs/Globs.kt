package rego4k.stdlib.globs

import rego4k.types.Type
import rego4k.builtins.*
import rego4k.values.*

/** The glob builtins: `glob.match` and `glob.quote_meta`. */
internal object Globs {
    private val cache = java.util.concurrent.ConcurrentHashMap<Pair<String, Set<Int>>, GlobPattern>()

    /** The delimiters of `glob.match`. Each one must be one rune. An empty array gives `.`, and null gives no delimiter. */
    private fun delimiters(arg: Value): Set<Int> = when (arg) {
        is Null -> emptySet()
        is Arr -> arg.items.map { item ->
            val runes = ((item as? Str) ?: throw OperandTypeException("operand 2 must be array of strings but got array containing ${item.typeName}")).value.codePoints().toArray()
            runes.singleOrNull() ?: throw OperandTypeException("operand 2 must be array of runes but got array containing string")
        }.toSet().ifEmpty { setOf('.'.code) }
        else -> throw typeError(2, arg, "array", "null")
    }

    val all = listOf(
        Builtin("glob.match", Type.function(Type.STRING, Type.anyOf(Type.NULL, Type.arrayOf(Type.STRING)), Type.STRING, result = Type.BOOLEAN)) { args ->
            val pattern = args.str(0)
            val delimiters = delimiters(args[1])
            Bool(cache.getOrPut(pattern to delimiters) { GlobPattern(pattern, delimiters) }.matches(args.str(2)))
        },
        Builtin("glob.quote_meta", Type.function(Type.STRING, result = Type.STRING)) { args ->
            val s = args.str(0)
            val sb = StringBuilder()
            for (c in s) { if (c in "*?\\[]{}") sb.append('\\'); sb.append(c) }
            Str(sb.toString())
        },
    )
}
