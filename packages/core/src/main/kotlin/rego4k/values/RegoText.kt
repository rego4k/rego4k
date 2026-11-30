package rego4k.values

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
            is Num -> sb.append(v.text)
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

    /** Writes [s] with the escapes of Go's `strconv.Quote`, as OPA does. A code point that Go cannot print gets an escape. */
    private fun quote(s: String, sb: StringBuilder) {
        sb.append('"')
        s.codePoints().forEach { c ->
            when (c) {
                '"'.code -> sb.append("\\\"")
                '\\'.code -> sb.append("\\\\")
                0x07 -> sb.append("\\a")
                '\b'.code -> sb.append("\\b")
                0x0c -> sb.append("\\f")
                '\n'.code -> sb.append("\\n")
                '\r'.code -> sb.append("\\r")
                '\t'.code -> sb.append("\\t")
                0x0b -> sb.append("\\v")
                else -> when {
                    isGoPrintable(c) -> sb.appendCodePoint(c)
                    c < 0x80 -> sb.append(String.format("\\x%02x", c))
                    c < 0x10000 -> sb.append(String.format("\\u%04x", c))
                    else -> sb.append(String.format("\\U%08x", c))
                }
            }
        }
        sb.append('"')
    }

    /** Go's `strconv.IsPrint`: letters, marks, numbers, punctuation, symbols and the ASCII space. */
    internal fun isGoPrintable(c: Int) = c == ' '.code || Character.getType(c).toByte() !in notPrintable

    private val notPrintable = setOf(
        Character.SPACE_SEPARATOR, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR, Character.CONTROL,
        Character.FORMAT, Character.SURROGATE, Character.PRIVATE_USE, Character.UNASSIGNED,
    )
}
