package rego4k.fuzz.generation.changes

import rego4k.fuzz.generation.Program
import rego4k.fuzz.generation.Rule

/**
 * The forms of the program [p] with one part removed: the input, a rule, an expression, a `with` modifier or an `else`
 * branch. The query keeps one expression at least, because OPA rejects an empty query.
 */
fun smaller(p: Program): Sequence<Program> = sequence {
    if (p.input != null) yield(p.copy(input = null))
    for (m in p.modules.indices) for (i in p.modules[m].rules.indices) yield(p.withRules(m, p.modules[m].rules.without(i)))
    if (p.query.size > 1) for (i in p.query.indices) yield(p.copy(query = p.query.without(i)))
    for (i in p.query.indices) for (w in p.query[i].withs.indices)
        yield(p.copy(query = p.query.replace(i, p.query[i].withWiths(p.query[i].withs.without(w)))))
    for (m in p.modules.indices) for ((i, r) in p.modules[m].rules.withIndex()) {
        if (r.elses.isNotEmpty()) yield(p.withRules(m, p.modules[m].rules.replace(i, r.copy(elses = r.elses.dropLast(1)))))
        val body = r.body ?: continue
        for (j in body.indices) yield(p.withRules(m, p.modules[m].rules.replace(i, r.copy(body = body.without(j).ifEmpty { null }))))
    }
}

/** The program with [rules] in the module [m]. */
private fun Program.withRules(m: Int, rules: List<Rule>) = copy(modules = modules.replace(m, modules[m].copy(rules = rules)))

private fun <T> List<T>.without(i: Int) = filterIndexed { j, _ -> j != i }

private fun <T> List<T>.replace(i: Int, item: T) = mapIndexed { j, x -> if (j == i) item else x }
