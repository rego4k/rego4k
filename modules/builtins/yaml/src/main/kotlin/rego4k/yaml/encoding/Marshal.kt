package rego4k.yaml.encoding

import rego4k.builtins.BuiltinException
import rego4k.encodings.JsonWriter
import rego4k.values.*
import rego4k.yaml.golang.GoValue
import rego4k.yaml.scalars.resolve
import rego4k.optins.Rego4kVolatile

/**
 * The YAML text of [value], as OPA's `yaml.marshal` writes it. OPA writes the value as JSON text, decodes the text
 * with go-yaml, and encodes the result with go-yaml.
 */
@OptIn(Rego4kVolatile::class)
fun marshal(value: Value): String = Emitter().document(JsonText().decode(value))

/**
 * Decodes a value as go-yaml decodes its JSON text from Go's `encoding/json`. The decoder changes some values:
 * - A number gets the type of its text as a plain scalar: `1` is an int, `1.0` and `1e2` are float64s,
 *   and `1e400` is a string.
 * - `encoding/json` escapes the control characters, U+2028 and U+2029, but not U+007F to U+009F, U+FFFE and U+FFFF.
 *   go-yaml rejects these, but it permits NEL (U+0085).
 * - go-yaml reads a NEL as a line break. In a quoted scalar, it folds a NEL and the spaces around it: one NEL becomes a
 *   space, and each further NEL becomes a line feed. A key with a NEL is an error, because a key must be on one line.
 */
private class JsonText {
    /** The line in the JSON text, from 0. Each NEL starts a new line. */
    private var line = 0

    fun decode(value: Value): GoValue = decodeValue(value)

    /** A [DeepRecursiveFunction] keeps the nested calls on the heap, not on the stack, so a value can have any depth of nesting. */
    private val decodeValue = DeepRecursiveFunction<Value, GoValue> { value ->
        when (value) {
            is Null -> GoValue.Nil
            is Bool -> GoValue.Bool(value.value)
            is Num -> resolve("", JsonWriter.write(value).toString()).value
            is Str -> GoValue.Str(string(value.value))
            is Arr -> GoValue.Slice(value.items.map { callRecursive(it) })
            is SetV -> GoValue.Slice(value.map { callRecursive(it) })
            is Obj -> {
                val start = line
                val entries = value.entries.map { (k, v) -> JsonWriter.jsonKey(k) to v }.sortedWith { a, b -> a.first.compareTo(b.first) }
                GoValue.Map(entries.associate { (k, v) -> GoValue.Str(key(k.value, start)) to callRecursive(v) }, stringKeys = true)
            }
        }
    }

    /** libyaml gives the line of the mapping, or if the mapping starts in the first line, the line after the key. */
    private fun key(key: String, mappingLine: Int): String {
        val decoded = string(key)
        if (NEL in key) throw BuiltinException("yaml: line ${if (mappingLine != 0) mappingLine else line}: did not find expected ',' or '}'")
        return decoded
    }

    private fun string(s: String): String {
        if (s.any { it in '\u007f'..'\u0084' || it in '\u0086'..'\u009f' || it == '￾' || it == '￿' }) {
            throw BuiltinException("yaml: control characters are not allowed")
        }
        val breaks = s.count { it == NEL }
        if (breaks == 0) return s
        line += breaks
        return FOLDED_BREAKS.replace(s) { blanks ->
            val count = blanks.value.count { it == NEL }
            if (count == 1) " " else "\n".repeat(count - 1)
        }
    }

    private companion object {
        const val NEL = '\u0085'
        val FOLDED_BREAKS = Regex(" *$NEL[ $NEL]*")
    }
}
