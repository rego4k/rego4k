package rego4k.cli.opa.parse

import rego4k.values.Arr
import rego4k.values.Bool
import rego4k.values.Null
import rego4k.values.Num
import rego4k.values.Obj
import rego4k.values.Str
import rego4k.values.Value
import rego4k.values.RegoText

/**
 * The tree of a module, as OPA's `ast.Pretty` writes it for `opa parse --format pretty`, from OPA's AST JSON. Each line
 * is a node, with one space of indent for each level: the type of the node, or the value of a scalar or a var.
 *
 * It copies OPA's walk of the AST (`BeforeAfterVisitor`), with these quirks of OPA:
 * - A term has no line, only its value has.
 * - The head of a rule shows its ref, and not its key.
 * - An import shows its alias. If it has no alias, the line has only spaces.
 * - OPA uses the text of a string as a format of Go's `fmt.Fprintf`, so `%s` becomes `%!s(MISSING)` (see [GoFormat]).
 * - A wildcard, for example `$0`, is `_`.
 * - The members of an object are in the order of their keys. OPA's AST JSON has them in this order too.
 */
object AstPretty {
    fun text(module: Value): String = Printer().apply { module(module as Obj) }.text.toString()

    private class Printer {
        val text = StringBuilder()
        private var depth = -1

        fun module(m: Obj) = node("module") {
            node("package") { ref((m["package"] as Obj).array("path").orEmpty()) }
            m.array("imports").orEmpty().forEach { import -> import as Obj
                node("import") {
                    term(import["path"]!!)
                    node((import["alias"] as Str?)?.value.orEmpty())
                }
            }
            m.array("rules").orEmpty().forEach { rule(it as Obj) }
            m.array("annotations").orEmpty().forEach { _ -> node("annotations") }
            m.array("comments").orEmpty().forEach { _ -> node("comment") }
        }

        private fun rule(rule: Obj) {
            node("rule") {
                val head = rule["head"] as Obj
                node("head") {
                    ref(head.array("ref").orEmpty())
                    head.array("args")?.takeIf { it.isNotEmpty() }?.let { args -> node("args") { args.forEach(::term) } }
                    head["value"]?.let(::term)
                }
                body(rule.array("body").orEmpty())
                (rule["else"] as Obj?)?.let(::rule)
            }
        }

        private fun body(exprs: List<Value>) = node("body") { exprs.forEach { expr(it as Obj) } }

        private fun expr(e: Obj) {
            val negated = if (e["negated"] == Bool.TRUE) "negated " else ""
            node("expr ${negated}index=${(e["index"] as Num).text}") {
                when (val terms = e["terms"]) {
                    is Arr -> terms.items.forEach(::term)
                    is Obj -> when {
                        "symbols" in terms -> node("somedecl") { terms.array("symbols").orEmpty().forEach(::term) }
                        "domain" in terms -> node("every") {
                            terms["key"]?.takeIf { it !is Null }?.let(::term)
                            term(terms["value"]!!)
                            term(terms["domain"]!!)
                            body(terms.array("body").orEmpty())
                        }
                        "lhs" in terms -> node(if ((terms["type"] as Str).value == "and") "logicaland" else "logicalor") {
                            expr(terms["lhs"] as Obj)
                            expr(terms["rhs"] as Obj)
                        }
                        terms["type"] == Str("not") -> node("not") { body(terms.array("body").orEmpty()) }
                        else -> term(terms)
                    }
                    else -> {}
                }
                e.array("with").orEmpty().forEach { with -> with as Obj
                    node("with") {
                        term(with["target"]!!)
                        term(with["value"]!!)
                    }
                }
            }
        }

        /** A term: its value, without a line for the term itself. */
        private fun term(term: Value) {
            term as Obj
            val value = term["value"]
            when (val type = (term["type"] as Str).value) {
                "null" -> node("null")
                "boolean", "number" -> node((value as? Num)?.text ?: value.toString())
                "string" -> node(GoFormat.withoutArgs(RegoText.quote((value as Str).value)))
                "var" -> node((value as Str).value.let { if (it.startsWith("$")) "_" else it })
                "ref" -> ref((value as Arr).items)
                "call", "array", "set" -> node(type) { (value as Arr).items.forEach(::term) }
                "object" -> node("object") {
                    (value as Arr).items.map { (it as Arr).items }.forEach { (k, v) ->
                        term(k)
                        term(v)
                    }
                }
                "arraycomprehension", "setcomprehension" -> node(type) {
                    term((value as Obj)["term"]!!)
                    body(value.array("body").orEmpty())
                }
                "objectcomprehension" -> node(type) {
                    term((value as Obj)["key"]!!)
                    term(value["value"]!!)
                    body(value.array("body").orEmpty())
                }
                else -> node(type)
            }
        }

        private fun ref(parts: List<Value>) = node("ref") { parts.forEach(::term) }

        /** A line for a node, with one space for each level, and the lines of its [children] one level deeper. */
        private fun node(label: String, children: () -> Unit = {}) {
            depth++
            text.append(" ".repeat(depth)).append(label).append('\n')
            children()
            depth--
        }
    }

    private fun Obj.array(name: String): List<Value>? = (this[name] as Arr?)?.items

    private operator fun Obj.contains(name: String): Boolean = this[Str(name)] != null
}
