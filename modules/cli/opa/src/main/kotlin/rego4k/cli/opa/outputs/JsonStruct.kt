package rego4k.cli.opa.outputs

import rego4k.encodings.AstJsonText
import rego4k.encodings.JsonWriter
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value

/**
 * A JSON object whose [members] keep their order, as Go's `encoding/json` writes the fields of a struct. An [Obj]
 * cannot do this, because Go writes the keys of a map in their order, and an [Obj] is a map. The value of
 * a member is a [JsonStruct], a list of these values, a [Value], or an [AstNode].
 */
class JsonStruct(val members: List<Pair<String, Any>>) {
    /** The JSON text, as Go's `json.Encoder` writes it with an indent of two spaces: with a newline at the end. */
    fun indented(): String = buildString {
        write(this@JsonStruct, 0, this)
        append('\n')
    }

    /** The struct as a [Value], as Go reads the JSON of a struct into a map: the members lose their order. */
    fun value(): Value = Obj(members.map { (key, value) -> Str(key) to value(value) })

    private companion object {
        fun value(node: Any): Value = when (node) {
            is Value -> node
            is JsonStruct -> node.value()
            is AstNode -> node.value
            is List<*> -> Arr(node.filterNotNull().map(::value))
            else -> error("no JSON for ${node::class}")
        }

        fun write(node: Any, depth: Int, sb: StringBuilder) {
            val indent = "  ".repeat(depth)
            when (node) {
                is Value -> sb.append(JsonWriter.pretty(node, indent, "  ").removePrefix(indent))
                is AstNode -> sb.append(AstJsonText.indented(node.value).trimEnd('\n').replace("\n", "\n$indent"))
                is JsonStruct -> elements(node.members, "{", "}", depth, sb) { (key, value) ->
                    JsonWriter.quote(key, sb)
                    sb.append(": ")
                    write(value, depth + 1, sb)
                }
                is List<*> -> elements(node.filterNotNull(), "[", "]", depth, sb) { write(it, depth + 1, sb) }
                else -> error("no JSON for ${node::class}")
            }
        }

        fun <T> elements(elements: List<T>, start: String, end: String, depth: Int, sb: StringBuilder, element: (T) -> Unit) {
            sb.append(start)
            if (elements.isEmpty()) {
                sb.append(end)
                return
            }
            elements.forEachIndexed { i, e ->
                sb.append(if (i == 0) "\n" else ",\n").append("  ".repeat(depth + 1))
                element(e)
            }
            sb.append('\n').append("  ".repeat(depth)).append(end)
        }
    }
}
