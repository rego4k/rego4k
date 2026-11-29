package rego4k.encoding

import rego4k.*
import rego4k.value.*

/** Values and strings as Rego source text. [Value.toString] uses this form, and so do error messages. */
object RegoText {
    /** [v] as Rego source text, for example `{"a": [1, 2], "b": {true}}`. The empty set is `set()`. */
    fun format(v: Value): String = buildString { format(v, this) }

    /** [s] as a Rego string literal, with escapes: `a"b` is `"a\"b"`. */
    fun quote(s: String): String = buildString { quote(s, this) }

    private fun format(v: Value, sb: StringBuilder) {
        when (v) {
            is Null -> sb.append("null")
            is Bool -> sb.append(v.value)
            is Num -> sb.append(Num.format(v.value))
            is Str -> quote(v.value, sb)
            is Arr -> { sb.append('['); v.items.forEachIndexed { i, x -> if (i > 0) sb.append(", "); format(x, sb) }; sb.append(']') }
            is SetV -> if (v.isEmpty()) sb.append("set()") else {
                sb.append('{'); v.forEachIndexed { i, x -> if (i > 0) sb.append(", "); format(x, sb) }; sb.append('}')
            }
            is Obj -> {
                sb.append('{')
                v.entries.forEachIndexed { i, e -> if (i > 0) sb.append(", "); format(e.key, sb); sb.append(": "); format(e.value, sb) }
                sb.append('}')
            }
        }
    }

    private fun quote(s: String, sb: StringBuilder) {
        sb.append('"')
        for (c in s) when (c) {
            '"' -> sb.append("\\\""); '\\' -> sb.append("\\\\"); '\n' -> sb.append("\\n"); '\r' -> sb.append("\\r"); '\t' -> sb.append("\\t")
            else -> if (c < ' ') sb.append(String.format("\\u%04x", c.code)) else sb.append(c)
        }
        sb.append('"')
    }
}
