package rego4k.fuzz.partial

import rego4k.fuzz.comparison.Json
import rego4k.fuzz.generation.changes.isRefName

/**
 * The Rego text of the result of a partial evaluation: one module for each support module, and the package
 * `fuzz_residual` with the rule `r`. The rule holds each value of the var [output] in a solution of a residual query.
 * [queries] and [modules] are OPA's AST JSON, so the function can write the result of rego4k and of OPA.
 */
fun residualText(queries: List<Json>, modules: List<Json>, output: String): List<String> =
    modules.map { module((it as Json.Object)) } + ("package fuzz_residual\n\n" + queries.joinToString("") { rule("r contains $output", it) })

private fun module(module: Json.Object): String {
    val path = (module.obj("package")["path"] as Json.Array).items.drop(1)
    val rules = module.items("rules").joinToString("") { r ->
        val rule = r as Json.Object
        val head = head(rule.obj("head"))
        if (rule["default"] != null) "default $head\n" else rule(head, rule["body"]!!)
    }
    return "package ${ref(path)}\n\n$rules"
}

private fun head(head: Json.Object): String {
    val args = head["args"]?.let { list(it, "(", ")") }.orEmpty()
    val value = head["value"]?.let { " := ${term(it)}" } ?: head["key"]?.let { " contains ${term(it)}" }.orEmpty()
    return ref(head.items("ref")) + args + value
}

/** A rule. The compiler rejects a local var that occurs only one time, for example the key of `every` in OPA's AST. Thus it becomes a wildcard. */
private fun rule(head: String, body: Json): String {
    val text = "$head if { ${body(body)} }\n"
    val uses = LOCAL.findAll(text).groupingBy { it.value }.eachCount()
    return LOCAL.replace(text) { if (uses[it.value] == 1) "_" else it.value }
}

private fun body(body: Json): String = (body as Json.Array).items.joinToString("; ") { expr(it as Json.Object) }

private fun expr(expr: Json.Object): String {
    val text = when (val terms = expr["terms"]!!) {
        is Json.Array -> call(terms.items)
        is Json.Object -> when {
            terms["domain"] != null -> "every ${term(terms["key"]!!)}, ${term(terms["value"]!!)} in ${term(terms["domain"]!!)} { ${body(terms["body"]!!)} }"
            terms["symbols"] != null -> "some ${terms.items("symbols").joinToString(", ", transform = ::term)}"
            else -> when (val type = terms.string("type")) {
                "and", "or" -> "{ ${body(terms["lhs"]!!)} } $type { ${body(terms["rhs"]!!)} }"
                "not" -> "not { ${body(terms["body"]!!)} }"
                else -> term(terms)
            }
        }
        else -> error("an expression has no terms: ${expr.text()}")
    }
    val withs = (expr["with"] as Json.Array?)?.items.orEmpty().joinToString("") { with -> (with as Json.Object).let { " with ${term(it["target"]!!)} as ${term(it["value"]!!)}" } }
    return (if (expr["negated"] != null) "not " else "") + text + withs
}

private fun call(terms: List<Json>): String {
    val operator = term(terms.first())
    val args = terms.drop(1).map(::term)
    return if (operator == "eq" && args.size == 2) "${args[0]} = ${args[1]}" else "$operator${args.joinToString(", ", "(", ")")}"
}

private fun term(json: Json): String {
    val term = json as Json.Object
    val value = term["value"]
    return when (val type = term.string("type")) {
        "null" -> "null"
        "boolean", "number", "string" -> value!!.text()
        "var" -> variable(term)
        "ref" -> ref((value as Json.Array).items)
        "array" -> list(value!!, "[", "]")
        "set" -> if ((value as Json.Array).items.isEmpty()) "set()" else list(value, "{", "}")
        "object" -> (value as Json.Array).items.joinToString(", ", "{", "}") { pair -> (pair as Json.Array).items.joinToString(": ", transform = ::term) }
        "call" -> call((value as Json.Array).items)
        "arraycomprehension" -> comprehension(value, "[", "]")
        "setcomprehension", "objectcomprehension" -> comprehension(value, "{", "}")
        else -> error("a residual query has no term of the type $type")
    }
}

private fun comprehension(value: Json?, start: String, end: String): String {
    val parts = value as Json.Object
    val head = parts["term"]?.let(::term) ?: "${term(parts["key"]!!)}: ${term(parts["value"]!!)}"
    return "$start$head | ${body(parts["body"]!!)}$end"
}

/** A ref: its first term is the name of a document, of a rule or of a function, or a term with a value. */
private fun ref(terms: List<Json>): String {
    val head = terms.first() as Json.Object
    val name = if (head.string("type") == "string") head.string("value") else term(head)
    return name + terms.drop(1).joinToString("") { key ->
        val text = ((key as Json.Object)["value"] as? Json.Text)?.value.takeIf { key.string("type") == "string" }
        if (text != null && isRefName(text)) ".$text" else "[${term(key)}]"
    }
}

/** A var. OPA names a wildcard `$0`, and Rego text cannot have this name. */
private fun variable(term: Json.Object): String = term.string("value").replace("$", "__local_wildcard")

private fun list(json: Json, start: String, end: String) = (json as Json.Array).items.joinToString(", ", start, end, transform = ::term)

private fun Json.Object.obj(key: String) = this[key] as Json.Object
private fun Json.Object.items(key: String) = (this[key] as Json.Array).items
private fun Json.Object.string(key: String) = (this[key] as Json.Text).value

/** The vars that a compiler made. */
private val LOCAL = Regex("""\b__local\w*""")
