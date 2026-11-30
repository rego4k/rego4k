package rego4k.stdlib.globs

import rego4k.types.Type
import java.util.regex.Pattern
import rego4k.builtins.*
import rego4k.values.*

/** The glob builtins: `glob.match` and `glob.quote_meta`. */
internal object Globs {
    /** Translates a gobwas/glob pattern into a regex. */
    fun toRegex(glob: String, delimiters: List<String>): String {
        val notDelim = if (delimiters.isEmpty()) "." else "[^" + delimiters.joinToString("") { d ->
            d.map { c -> if (c in "\\[]^-&") "\\$c" else c.toString() }.joinToString("")
        } + "]"
        val sb = StringBuilder("^")
        var i = 0
        var inAlt = 0
        while (i < glob.length) {
            val c = glob[i]
            when {
                c == '\\' -> {
                    i++
                    if (i >= glob.length) throw BuiltinException("unexpected end of input")
                    sb.append(Pattern.quote(glob[i].toString()))
                }
                c == '*' -> if (i + 1 < glob.length && glob[i + 1] == '*') { sb.append(".*"); i++ } else sb.append("$notDelim*")
                c == '?' -> sb.append(notDelim)
                c == '[' -> {
                    val end = glob.indexOf(']', i + 1)
                    if (end < 0) throw BuiltinException("unexpected end of input")
                    var body = glob.substring(i + 1, end)
                    val neg = body.startsWith("!")
                    if (neg) body = body.substring(1)
                    sb.append('[').append(if (neg) "^" else "").append(body.replace("\\", "\\\\").replace("[", "\\[")).append(']')
                    i = end
                }
                c == '{' -> { inAlt++; sb.append("(?:") }
                c == '}' && inAlt > 0 -> { inAlt--; sb.append(")") }
                c == ',' && inAlt > 0 -> sb.append("|")
                else -> sb.append(Pattern.quote(c.toString()))
            }
            i++
        }
        if (inAlt > 0) throw BuiltinException("unexpected end of input")
        return sb.append("$").toString()
    }

    private val cache = java.util.concurrent.ConcurrentHashMap<Pair<String, List<String>>, Pattern>()

    val all = listOf(
        Builtin("glob.match", Type.function(Type.STRING, Type.anyOf(Type.NULL, Type.arrayOf(Type.STRING)), Type.STRING, result = Type.BOOLEAN)) { args ->
            val pattern = args.str(0)
            val delims: List<String> = when (val d = args[1]) {
                is Null -> emptyList()
                is Arr -> d.items.map { (it as? Str)?.value ?: throw OperandTypeException("operand 2 must be array of strings but got array containing ${it.typeName}") }
                    .ifEmpty { listOf(".") }
                else -> throw typeError(2, d, "array", "null")
            }
            val p = cache.getOrPut(pattern to delims) { Pattern.compile(toRegex(pattern, delims), Pattern.DOTALL) }
            Bool(p.matcher(args.str(2)).matches())
        },
        Builtin("glob.quote_meta", Type.function(Type.STRING, result = Type.STRING)) { args ->
            val s = args.str(0)
            val sb = StringBuilder()
            for (c in s) { if (c in "*?\\[]{}") sb.append('\\'); sb.append(c) }
            Str(sb.toString())
        },
    )
}
