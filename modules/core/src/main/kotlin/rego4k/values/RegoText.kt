package rego4k.values

/** Values and strings as Rego source text. [Value.toString] uses this form, and so do error messages. */
object RegoText {
    /** [v] as Rego source text, for example `{"a": [1, 2], "b": {true}}`. The empty set is `set()`. */
    fun format(v: Value): String = buildString { format(v, this) }

    /** [s] as a Rego string literal, with escapes: `a"b` is `"a\"b"`. */
    fun quote(s: String): String = buildString {
        append('"')
        s.codePoints().forEach { escape(it, this) }
        append('"')
    }

    /**
     * Writes [v] to [sb]. The function uses a loop and a stack of the texts and values that it must still write, not
     * recursion. Thus a value can have any depth of nesting.
     */
    private fun format(v: Value, sb: StringBuilder) {
        val todo = ArrayList<Any>() // the texts and values to write, the next one last
        todo += v
        while (todo.isNotEmpty()) {
            when (val x = todo.removeLast()) {
                is String -> sb.append(x)
                is Null -> sb.append("null")
                is Bool -> sb.append(x.value)
                is Num -> sb.append(x.text)
                is Str -> quote(x, sb)
                is Arr -> { sb.append('['); todo += "]"; push(x.items, todo) }
                is SetV -> if (x.isEmpty()) sb.append("set()") else { sb.append('{'); todo += "}"; push(x.toList(), todo) }
                is Obj -> {
                    sb.append('{')
                    todo += "}"
                    x.entries.reversed().forEachIndexed { i, e -> todo += e.value; todo += ": "; todo += e.key; if (i < x.size - 1) todo += ", " }
                }
            }
        }
    }

    /** Adds [items] to [todo], with `, ` between them, so that the first item comes next. */
    private fun push(items: List<Value>, todo: MutableList<Any>) {
        items.asReversed().forEachIndexed { i, item -> todo += item; if (i < items.size - 1) todo += ", " }
    }

    /**
     * Writes [s] with the escapes of Go's `strconv.Quote`, as OPA does. A code point that Go cannot print gets an
     * escape, and so does each byte that is not part of a valid UTF-8 sequence, for example `\xff`.
     */
    private fun quote(s: Str, sb: StringBuilder) {
        sb.append('"')
        s.forEachRune(onRune = { escape(it, sb) }, onInvalidByte = { sb.append(String.format("\\x%02x", it)) })
        sb.append('"')
    }

    /** Writes the code point [c] to [sb], with the escape that Go's `strconv.Quote` gives it, if any. */
    private fun escape(c: Int, sb: StringBuilder) {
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

    /** Go's `strconv.IsPrint`: letters, marks, numbers, punctuation, symbols and the ASCII space. */
    internal fun isGoPrintable(c: Int) = c == ' '.code || Character.getType(c).toByte() !in notPrintable

    private val notPrintable = setOf(
        Character.SPACE_SEPARATOR, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR, Character.CONTROL,
        Character.FORMAT, Character.SURROGATE, Character.PRIVATE_USE, Character.UNASSIGNED,
    )
}
