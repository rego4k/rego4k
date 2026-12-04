package rego4k.fuzz.comparison

/**
 * The result of a partial evaluation as the rows of an [Outcome.Solutions], so that the comparison can compare it. The
 * two evaluators give other names to the vars that they make, and another order to the rules of a support module.
 * Thus the rows hold a normal form:
 * - A var that an evaluator made gets a new name, in the order of its first use in each residual query and in each rule.
 *   These vars are the locals of OPA (`__local0__`), the wildcards (`$0`) and the vars with a number at the end. A var
 *   of the [query] keeps its name.
 * - The order of use goes through the members of an object in the order of their keys. The two evaluators write the
 *   members of a node in different orders, for example the `key` and the `body` of `every` or the `head` and the
 *   `body` of a rule.
 * - A support rule of a negation (`__not1_0_2__`) gets a new name, in the order of its first use.
 * - The target of a `with` modifier that is a var is a ref of the var. OPA's compiler of queries makes a ref of a
 *   builtin target only at the top level of the query, but the two mean the same builtin.
 * - Each residual query is a row `["query", <body>]`. Each support module is a row `["module", <package>, <rules>]`,
 *   with its rules sorted by their text.
 *
 * [queries] and [modules] are OPA's AST JSON, as `opa eval --partial --format json` writes them.
 */
fun residualRows(query: String, queries: List<Json>, modules: List<Json>): List<String> {
    val keep = IDENTIFIER.findAll(query).map { it.value }.toSet()
    val notRules = HashMap<String, String>()
    fun notRule(v: Json.Text) = if (NOT_RULE.matches(v.value)) Json.Text(notRules.getOrPut(v.value) { "__not${notRules.size}__" }) else v
    fun renameNotRules(v: Json): Json = when (v) {
        is Json.Text -> notRule(v)
        is Json.Array -> Json.Array(v.items.map(::renameNotRules))
        is Json.Object -> Json.Object(v.members.toSortedMap().mapValues { renameNotRules(it.value) })
        else -> v
    }
    fun rename(v: Json, vars: HashMap<String, String>): Json = when (v) {
        is Json.Text -> notRule(v)
        is Json.Array -> Json.Array(v.items.map { rename(it, vars) })
        is Json.Object -> withTarget(v)?.let { rename(it, vars) } ?: run {
            val type = (v["type"] as? Json.Text)?.value
            val value = v["value"]
            when {
                type == "var" && value is Json.Text && value.value !in keep && GENERATED.matches(value.value) ->
                    Json.Object(v.members + ("value" to Json.Text(vars.getOrPut(value.value) { "v${vars.size}" })))
                else -> Json.Object(v.members.toSortedMap().mapValues { (key, x) ->
                    // The operator of a call keeps its vars: it is a ref to a function. Only a support rule of a negation gets a new name.
                    if ((key == "terms" || key == "value" && type == "call") && x is Json.Array && x.items.isNotEmpty()) {
                        Json.Array(listOf(renameNotRules(x.items.first())) + x.items.drop(1).map { rename(it, vars) })
                    } else {
                        rename(x, vars)
                    }
                })
            }
        }
        else -> v
    }
    val rows = queries.map { Json.Array(listOf(Json.Text("query"), rename(it, HashMap()))).text() }
    return rows + modules.map { module ->
        val m = module as Json.Object
        val rules = ((m["rules"] as Json.Array).items.map { rename(it, HashMap()) }).sortedBy { it.text() }
        Json.Array(listOf(Json.Text("module"), m["package"]!!, Json.Array(rules))).text()
    }
}

private val IDENTIFIER = Regex("[A-Za-z_][A-Za-z0-9_]*")

/** The vars that the evaluators make: OPA's locals, wildcards, and the vars with the number of a query. */
private val GENERATED = Regex("""^(__local.*|\$.*|.*\d)$""")

private val NOT_RULE = Regex("""^__not\d+_\d+_\d+__$""")

/** The `with` modifier [v] with its target as a ref, if the target is a var. Else null. */
private fun withTarget(v: Json.Object): Json.Object? {
    val target = v["target"] as? Json.Object ?: return null
    if ((target["type"] as? Json.Text)?.value != "var") return null
    return Json.Object(v.members + ("target" to Json.Object(mapOf("type" to Json.Text("ref"), "value" to Json.Array(listOf(target))))))
}
