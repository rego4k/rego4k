package rego4k.encodings

import rego4k.values.*

/**
 * Writes a [Value] as JSON text. The text is the same as Go's `encoding/json` writes in OPA.
 *
 * Use this writer for JSON text that a policy makes or that a builtin sends: `json.marshal`,
 * `json.marshal_with_options`, `http.send` request bodies, AWS request signatures and JWTs. A signature
 * covers the exact bytes, so the bytes must be the same as in OPA. See [JsonReader] for the reason that this
 * code does not use a JSON library.
 *
 * The output:
 * - It is compact: there are no spaces. [pretty] gives the indented form of `json.MarshalIndent`.
 * - Object keys are in the order of their bytes, as Go sorts map keys. A key that is not a string
 *   becomes its JSON text ([jsonKey]), for example `{1.0: "a", [1]: "b"}` becomes `{"1.0":"a","[1]":"b"}`.
 * - Sets become arrays, in the order of the set.
 * - `<`, `>` and `&` become `\u003c`, `\u003e` and `\u0026` if `escapeHtml` is true, as in Go's `json.Marshal`.
 *   U+2028 and U+2029 always become escapes. Backspace and form feed become `\b` and `\f`, as in Go 1.22 and later.
 *   Other control characters become `\u00XX`.
 * - Numbers have their [Num.jsonText], for example `1.0` and `1e2` from source, and `100` for a computed number.
 */
object JsonWriter {
    @JvmStatic
    @JvmOverloads
    fun write(v: Value, sb: StringBuilder = StringBuilder(), escapeHtml: Boolean = true): StringBuilder = write(v, sb, escapeHtml, null)

    /** The indented form of Go's `json.MarshalIndent`: each element on its own line, after the [prefix] and one [indent] for each level. */
    @JvmStatic
    @JvmOverloads
    fun pretty(v: Value, prefix: String, indent: String, escapeHtml: Boolean = true): String =
        write(v, StringBuilder(prefix), escapeHtml, Indent(prefix, indent)).toString()

    private class Indent(val prefix: String, val indent: String)

    /** A value to write, and its depth of nesting. */
    private data class Nested(val value: Value, val depth: Int)

    /**
     * Writes [v] to [sb], compact or with an [indent]. The function uses a loop and a stack of the texts and values
     * that it must still write, not recursion. Thus a value can have any depth of nesting.
     */
    private fun write(v: Value, sb: StringBuilder, escapeHtml: Boolean, indent: Indent?): StringBuilder {
        fun newline(depth: Int) = if (indent == null) "" else "\n" + indent.prefix + indent.indent.repeat(depth)
        val todo = ArrayList<Any>() // the texts and the Nested values to write, the next one last
        todo += Nested(v, 0)
        while (todo.isNotEmpty()) {
            val x = todo.removeLast()
            if (x is String) { sb.append(x); continue }
            val (value, depth) = x as Nested
            // The elements of a collection: the key text of a member of an object (or null), and the value.
            val elements: List<Pair<Str?, Value>> = when (value) {
                is Null -> { sb.append("null"); continue }
                is Bool -> { sb.append(value.value); continue }
                is Num -> { sb.append(value.jsonText); continue }
                is Str -> { quote(value.value, sb, escapeHtml); continue }
                is Arr -> value.items.map { null to it }
                is SetV -> value.map { null to it }
                is Obj -> jsonEntries(value).map { (k, x) -> k to x }
            }
            val (start, end) = if (value is Obj) "{" to "}" else "[" to "]"
            sb.append(start)
            if (elements.isEmpty()) { sb.append(end); continue }
            todo += newline(depth) + end
            for (i in elements.indices.reversed()) {
                val (key, element) = elements[i]
                todo += Nested(element, depth + 1)
                val keyText = key?.let { buildString { quote(it.value, this, escapeHtml); append(if (indent == null) ":" else ": ") } } ?: ""
                todo += (if (i > 0) "," else "") + newline(depth + 1) + keyText
            }
        }
        return sb
    }

    /**
     * The JSON key of the object key [k], as OPA makes it: a string stays the same, and another value becomes its
     * compact JSON text, for example `1.0`, `null` or `[1,"a"]`.
     */
    @JvmStatic
    fun jsonKey(k: Value): Str = k as? Str ?: Str(write(k).toString())

    /**
     * The entries of [o] with their JSON keys, in the order of the bytes of the keys, as Go sorts map keys. If two keys
     * have the same JSON key, for example `1` and `"1"`, the key that is later in the order of values wins, as in OPA.
     */
    private fun jsonEntries(o: Obj): Map<Str, Value> =
        o.entries.associate { (k, x) -> jsonKey(k) to x }.toSortedMap(naturalOrder<Value>())

    @JvmStatic
    @JvmOverloads
    fun quote(s: String, sb: StringBuilder, escapeHtml: Boolean = true) {
        sb.append('"')
        for (c in s) when {
            c == '"' -> sb.append("\\\"")
            c == '\\' -> sb.append("\\\\")
            c == '\n' -> sb.append("\\n")
            c == '\r' -> sb.append("\\r")
            c == '\t' -> sb.append("\\t")
            c == '\b' -> sb.append("\\b")
            c == '\u000c' -> sb.append("\\f")
            c < ' ' -> sb.append(String.format("\\u%04x", c.code))
            escapeHtml && (c == '<' || c == '>' || c == '&') -> sb.append(String.format("\\u%04x", c.code))
            c == ' ' || c == ' ' -> sb.append(String.format("\\u%04x", c.code))
            else -> sb.append(c)
        }
        sb.append('"')
    }

}
