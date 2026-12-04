package rego4k.bundles.shaking.dryruns

import rego4k.Rego
import rego4k.RegoFileName
import rego4k.ast.sources.Span
import rego4k.bundles.Bundle
import rego4k.bundles.shaking.Reachability
import rego4k.bundles.shaking.shake
import rego4k.optins.Rego4kVolatile

/**
 * A rule that the shaken bundle keeps: the module at [path], the [rows] of the rule in the original text of the module
 * (from 1), and the [entrypoints] that reach the rule.
 */
data class KeptRule(val path: String, val rows: IntRange, val entrypoints: List<String>)

/**
 * Each rule that `shake(rego, *entrypoints)` keeps, with the entrypoints that reach it, in the order of the modules and
 * of the rows. This function reaches the rules of each entrypoint alone. Thus a rule that two entrypoints use has the
 * two entrypoints, and a tool can show why [shake] keeps each rule:
 *
 * ```
 * bundle.keptRules(rego, "authz/allow", "authz/deny")
 * // KeptRule("lib/roles.rego", 4..4, ["authz/allow", "authz/deny"]): the two decisions call is_admin
 * ```
 *
 * The list has only rules. [shake] also keeps the `package` declarations, the imports, and the data. An entrypoint that
 * reaches no rule is in no [KeptRule]. [rego] compiles the modules.
 */
@OptIn(Rego4kVolatile::class)
fun Bundle.keptRules(rego: Rego, vararg entrypoints: String): List<KeptRule> {
    val root = compile(rego).compiled.root
    val reached = mutableMapOf<Pair<RegoFileName, Span>, List<String>>()
    for (entrypoint in entrypoints.distinct()) {
        val reachability = Reachability(root).apply { reach(entrypoint.split('/').filter { it.isNotEmpty() }) }
        for ((file, spans) in reachability.keptSpans()) for (span in spans) reached.merge(file to span, listOf(entrypoint), List<String>::plus)
    }
    val order = modules.keys.toList()
    return reached.entries.sortedWith(compareBy({ order.indexOf(it.key.first) }, { it.key.second.start })).map { (rule, entrypoints) ->
        val (file, span) = rule
        val source = modules.getValue(file).source
        KeptRule(file.value, rowOf(source, span.start)..rowOf(source, span.end - 1), entrypoints)
    }
}

/** The row (from 1) of the character at the [offset] of the [text]. */
private fun rowOf(text: String, offset: Int): Int = 1 + (0 until offset).count { text[it] == '\n' }
