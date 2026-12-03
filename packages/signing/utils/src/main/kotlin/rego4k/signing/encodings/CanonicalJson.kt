package rego4k.signing.encodings

import rego4k.encodings.JsonWriter
import rego4k.values.*

/**
 * The canonical JSON form of a value, as OPA computes it for the digest of a structured file of a signed bundle:
 * object keys in order, no whitespace, no HTML escapes, and each number with its original text, as Go's `json.Number` does.
 * Thus a change to the whitespace or the key order of a JSON document does not change its canonical form.
 *
 * ```
 * { "b": 1.0,  "a": [true] }   has the canonical form   {"a":[true],"b":1.0}
 * ```
 */
object CanonicalJson {
    fun write(v: Value): String = write(v, StringBuilder()).toString()

    private fun write(v: Value, sb: StringBuilder): StringBuilder {
        when (v) {
            is Num -> sb.append(v.text)
            is Arr -> { sb.append('['); v.items.forEachIndexed { i, x -> if (i > 0) sb.append(','); write(x, sb) }; sb.append(']') }
            is Obj -> {
                sb.append('{')
                v.entries.forEachIndexed { i, (k, x) ->
                    if (i > 0) sb.append(',')
                    JsonWriter.quote(JsonWriter.jsonKey(k).value, sb, escapeHtml = false)
                    sb.append(':')
                    write(x, sb)
                }
                sb.append('}')
            }
            else -> JsonWriter.write(v, sb, escapeHtml = false)
        }
        return sb
    }
}
