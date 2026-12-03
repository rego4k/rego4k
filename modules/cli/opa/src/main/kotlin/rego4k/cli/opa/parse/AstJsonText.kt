package rego4k.cli.opa.parse

import rego4k.encodings.JsonWriter
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value

/**
 * The text of OPA's AST JSON, as `opa parse --format json` writes it. OPA writes the members of each node in the order
 * of its fields, for example `head` before `body` in a rule. The [Value] of the AST has no order of its members, so
 * this writer gives them OPA's order: the order of [MEMBERS]. Each node of OPA's JSON has its members in this order.
 */
object AstJsonText {
    private val MEMBERS = listOf(
        "default", "else", "package", "path", "imports", "alias", "head", "name", "ref", "args", "index", "negated", "generated",
        "terms", "type", "symbols", "target", "term", "key", "value", "domain", "body", "assign", "with", "lhs", "rhs",
        "explicit_lhs", "explicit_rhs", "scope", "title", "description", "entrypoint", "organizations", "related_resources",
        "authors", "schemas", "compile", "custom", "labels", "annotations", "rules", "comments", "Text", "Location",
        "file", "row", "col", "text", "location",
    ).withIndex().associate { (i, name) -> name to i }

    /** The indented text of [ast], as Go's `json.MarshalIndent` with two spaces writes it, with a newline at the end. */
    fun indented(ast: Value): String = buildString {
        write(ast, 0, this)
        append('\n')
    }

    private fun write(value: Value, depth: Int, sb: StringBuilder) {
        val elements: List<Pair<String?, Value>> = when (value) {
            is Obj -> value.entries.map { (key, member) -> (key as Str).value to member }.sortedBy { (key, _) -> MEMBERS[key] ?: MEMBERS.size }
            is Arr -> value.items.map { null to it }
            else -> {
                JsonWriter.write(value, sb)
                return
            }
        }
        val (start, end) = if (value is Obj) "{" to "}" else "[" to "]"
        sb.append(start)
        if (elements.isEmpty()) {
            sb.append(end)
            return
        }
        elements.forEachIndexed { i, (key, element) ->
            sb.append(if (i == 0) "\n" else ",\n").append("  ".repeat(depth + 1))
            if (key != null) JsonWriter.quote(key, sb).also { sb.append(": ") }
            write(element, depth + 1, sb)
        }
        sb.append('\n').append("  ".repeat(depth)).append(end)
    }
}
