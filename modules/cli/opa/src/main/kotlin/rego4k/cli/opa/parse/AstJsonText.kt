package rego4k.cli.opa.parse

import rego4k.encodings.JsonWriter
import rego4k.values.Arr
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value

/**
 * The text of OPA's AST JSON, as `opa parse --format json` writes it. OPA writes the members of each node in the order
 * of its fields, for example `head` before `body` in a rule. The [Value] of the AST has no order of its members, so
 * this writer gives them OPA's order: the order of [MEMBERS]. Each node of OPA's JSON has its members in this order,
 * except `location`. Its place depends on the node (see [locationRank]).
 */
object AstJsonText {
    private val MEMBERS = listOf(
        "default", "else", "package", "path", "imports", "alias_location", "alias", "head", "name", "ref", "args", "index", "negated", "generated",
        "terms", "type", "symbols", "target", "term", "key", "value", "domain", "body", "assign", "with", "lhs", "rhs",
        "explicit_lhs", "explicit_rhs", "description", "entrypoint", "organizations", "related_resources",
        "authors", "schemas", "compile", "custom", "labels", "scope", "title", "annotations", "rules", "comments", "Text", "Location",
        "file", "row", "col", "text", "parts", "multi_line",
    ).withIndex().associate { (i, name) -> name to i.toDouble() }

    /**
     * The place of `location` in the members of a [node], which is a member [holder] of its parent node, or an item of an
     * array that is the member [holder]. A term and the package have the location first. An expression has it after
     * `index`, and an import after `path`. Each other node has it last.
     */
    private fun locationRank(node: Obj, holder: String?): Double = when {
        holder == "package" || node[Str("type")] != null -> -1.0
        node[Str("index")] != null -> MEMBERS.getValue("index") + 0.5
        holder == "imports" -> MEMBERS.getValue("path") + 0.5
        else -> MEMBERS.size.toDouble()
    }

    /** The indented text of [ast], as Go's `json.MarshalIndent` with two spaces writes it, with a newline at the end. */
    fun indented(ast: Value): String = buildString {
        write(ast, 0, null, this)
        append('\n')
    }

    private fun write(value: Value, depth: Int, holder: String?, sb: StringBuilder) {
        val elements: List<Pair<String?, Value>> = when (value) {
            is Obj -> value.entries.map { (key, member) -> (key as Str).value to member }.sortedBy { (key, _) ->
                if (key == "location") locationRank(value, holder) else MEMBERS[key] ?: MEMBERS.size.toDouble()
            }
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
            write(element, depth + 1, key ?: holder, sb)
        }
        sb.append('\n').append("  ".repeat(depth)).append(end)
    }
}
