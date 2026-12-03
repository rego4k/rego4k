package rego4k.evaluator.rules.indexes.conditions

import rego4k.ast.Expr
import rego4k.ast.exprkinds.Block
import rego4k.ast.exprkinds.Logic
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.*
import rego4k.ast.traversals.collectVars
import rego4k.ast.traversals.compareTerms
import rego4k.values.Num
import rego4k.optins.Rego4kVolatile

// The conditions that have alternatives: `a or b`, `a and b`, and an expression that uses a local that iterates a
// literal collection (`updateLogicalOr`, `updateLogicalAnd` and `updateIteration` in OPA's `v1/ast/index.go`).

/**
 * The maximum number of combinations of the positions of the iterations that one expression uses (OPA's
 * `maxDomainExpansion`). If an expression has more, the index does not expand it.
 */
private const val MAX_DOMAIN_EXPANSION = 4096

/**
 * A literal collection that some locals iterate (OPA's `iteration`): `some k, v in {"a": 1, "b": 2}` binds k to a key
 * and v to the value at that key, position by position. The key of a set item is the item, and the key of an array
 * item is its index.
 */
@Rego4kVolatile class Iteration(val keys: List<Term>, val values: List<Term>)

/** The [iteration] that a local takes part in, as its [key] or as its value (OPA's `binding`). */
@Rego4kVolatile class Binding(val iteration: Iteration, val key: Boolean) {
    fun at(pos: Int) = if (key) iteration.keys[pos] else iteration.values[pos]
}

/**
 * What the index reads from one operand of `and` or `or`, or from one position of an iteration (OPA's `operand`): the
 * alternative sets of conditions that satisfy it, and the memberships that hold for each of them. No alternative means
 * that the index read no condition.
 */
private class Operand(val alts: List<List<RefIndex>>, val memberships: List<Membership>)

/** `left and right`: the rule requires what each operand requires. */
@Rego4kVolatile suspend fun RefIndices.updateLogicalAnd(and: Logic.And, constants: Map<String, Term>) {
    for (op in listOf(operand(and.left, constants), operand(and.right, constants))) {
        require(op.alts)
        op.memberships.forEach(::recordMembership)
    }
}

/** `left or right`: the rule requires one of the operands (see [disjoin]). */
@Rego4kVolatile suspend fun RefIndices.updateLogicalOr(or: Logic.Or, constants: Map<String, Term>) =
    disjoin(listOf(operand(or.left, constants), operand(or.right, constants)))

/**
 * Records what the rule requires when one of [ops] must hold (OPA's `disjoin`): the alternatives of all of them, unless
 * one has none (then any value satisfies it). For a key with a membership in each operand, one membership with all the
 * collections.
 */
private fun RefIndices.disjoin(ops: List<Operand>) {
    if (ops.none { it.alts.isEmpty() }) require(ops.flatMap { it.alts })
    for (m in ops[0].memberships) {
        val others = ops.drop(1).map { op -> op.memberships.firstOrNull { it.key == m.key && it.each == m.each } }
        if (others.all { it != null }) recordMembership(Membership(m.key, m.collections + others.flatMap { it!!.collections }, m.each))
    }
}

/** Reads the operand [e] of `and` or `or` apart from the rule. Its locals are its own, so its constants are a copy. */
private suspend fun RefIndices.operand(e: Expr, constants: Map<String, Term>): Operand = indexApart(domains) { s ->
    val scoped = HashMap(constants)
    ((e.kind as? Block)?.body ?: listOf(e)).forEach { s.update(it, scoped) }
}

/**
 * Reads conditions with [update] into new indices apart from the rule (OPA's `indexApart`). The conditions of the
 * rule are [RefIndices.outer] for them, so a var can name their refs. A var condition becomes a condition [ANY]: the
 * ref must be defined, but the var of the operand does not name the ref outside the operand.
 */
private suspend fun RefIndices.indexApart(domains: Map<String, Binding>, update: suspend (RefIndices) -> Unit): Operand {
    val s = RefIndices(args, isVirtual, table, entries + outer.orEmpty(), HashMap(domains), HashMap(elements))
    update(s)
    val alts = s.paths()
    if (alts.size == 1 && alts[0].isEmpty()) return Operand(emptyList(), s.memberships)
    return Operand(alts.map { alt -> alt.map { if (it.isVar) RefIndex(it.ref, ANY, glob = it.glob) else it } }, s.memberships)
}

/**
 * The iteration that a local of [e] takes part in (OPA's `iterationOf`), if the combinations of the positions of all
 * the iterations of [e] are not more than [MAX_DOMAIN_EXPANSION]. The index does not expand `y = x`.
 */
@Rego4kVolatile fun RefIndices.iterationOf(e: Expr): Iteration? {
    if (domains.isEmpty() || isLocalAlias(e)) return null
    val vars = LinkedHashSet<String>().also { collectVars(e, it, deep = true, declarations = true) }
    val iterations = mutableListOf<Iteration>()
    for (v in vars) {
        val iteration = domains[v]?.iteration ?: continue
        if (iterations.none { it === iteration }) iterations += iteration
    }
    val product = iterations.fold(1L) { p, it -> minOf(p * it.keys.size, MAX_DOMAIN_EXPANSION + 1L) }
    return iterations.firstOrNull()?.takeIf { product <= MAX_DOMAIN_EXPANSION }
}

/** Returns true if [e] is `x = y` with two vars. */
private fun isLocalAlias(e: Expr): Boolean {
    val t = (e.kind as? TermExpr)?.term as? Call ?: return false
    return t.opName == "eq" && t.args.size == 2 && t.args.all { it is Var }
}

/**
 * Reads [e] as the `or` of [e] at each position of [iteration] (OPA's `updateIteration`). At each position, each local
 * of the iteration has its key or its value there: `some x in {"a", "b"}; input.y == x` reads as
 * `input.y == "a" or input.y == "b"`.
 */
@Rego4kVolatile suspend fun RefIndices.updateIteration(e: Expr, iteration: Iteration, constants: Map<String, Term>) {
    val rest = domains.filterValues { it.iteration !== iteration }
    val scoped = HashMap(constants)
    disjoin(iteration.keys.indices.map { pos ->
        for ((v, b) in domains) if (b.iteration === iteration) scoped[v] = b.at(pos)
        indexApart(rest) { s -> s.update(e, scoped) }
    })
}

/**
 * Records that the local [v], and the key next to it, iterate a literal collection, if [src] is `c[k]` and c is a
 * literal or a local with a literal value (OPA's `recordIteration`). The keys must be scalars, or the index records
 * nothing. If the values are not scalars, the index records only the key.
 */
@Rego4kVolatile fun RefIndices.recordIteration(v: Var, src: Term, constants: Map<String, Term>) {
    if (src !is Ref || src.path.size != 1) return
    val k = src.path[0] as? Var ?: return
    val head = src.head
    val collection = if (head is Var) constants[head.name] else head
    val (keys, values) = when (collection) {
        is SetTerm -> collection.items.sortedWith(::compareTerms).distinct().let { it to it }
        is ArrayTerm -> collection.items.indices.map { Scalar(Num(it)) } to collection.items
        is ObjectTerm -> collection.entries.sortedWith { a, b -> compareTerms(a.first, b.first) }.unzip()
        else -> return
    }
    if (keys.isEmpty() || keys.any { scalarOf(it) == null }) return
    val iteration = Iteration(keys, values)
    domains[k.name] = Binding(iteration, key = true)
    if (values.all { scalarOf(it) != null }) domains[v.name] = Binding(iteration, key = false)
}
