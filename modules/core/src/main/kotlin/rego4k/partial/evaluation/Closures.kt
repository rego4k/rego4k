package rego4k.partial.evaluation

import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.exprkinds.Block
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.Logic
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.Call
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.partial.copypropagation.CopyPropagator
import rego4k.partial.saves.SaveStack
import rego4k.partial.saves.Saved
import rego4k.partial.saves.SupportRule
import rego4k.partial.terms.arrayItems
import rego4k.partial.terms.bodyVars
import rego4k.partial.terms.compareTerms
import rego4k.partial.terms.isComprehension
import rego4k.partial.terms.objectEntries
import rego4k.partial.terms.setItems
import rego4k.partial.terms.hasRefOrCall
import rego4k.partial.terms.transform
import rego4k.partial.terms.exprVars
import rego4k.values.Bool

// The closures of the partial evaluator: `not` (OPA's `evalNot` and `evalNotPartial`) and `every` (OPA's `evalEvery`).

/** Evaluates the negated expression at [Eval.index]. An unknown in it gives the partial evaluation of the negation. */
fun Eval.evalNot(iter: EvalIter) {
    val e = expr
    if (unknownExpr(e, bindings)) return evalNotPartial(iter)
    val child = closure(negatedBody(e))
    child.run { child.defined = true }
    if (!child.defined) iter(this)
}

/**
 * The partial evaluation of `not e`: the evaluator evaluates `e` partially. If `e` has no residual query, the negation
 * holds. If the residual queries are small and simple, the evaluator saves the complement of each combination of their
 * expressions. If not, it writes the residual queries as a support rule, and saves `not` of the rule.
 */
private fun Eval.evalNotPartial(iter: EvalIter) {
    val child = closure(negatedBody(expr))
    val unknowns = s.saveSet.vars(caller.bindings)
    val cp = if (s.inlining.shallow) null else CopyPropagator(unknowns, s.arity, ensureNonEmptyBody = true)
    val saved = ArrayList<Body>()
    s.saveStack.pushQuery(emptyList())
    try {
        child.run {
            val plugged = SaveStack.plug(s.saveStack.peek(), caller.bindings)
            if (s.passesTypeCheck(plugged)) saved += cp?.apply(plugged) ?: plugged
        }
    } finally {
        s.saveStack.popQuery()
    }
    if (saved.isEmpty()) return iter(this)
    if (!canInlineNegation(unknowns, saved)) return evalNotPartialSupport(child.queryId, unknowns, saved, iter)
    complementedProduct(saved, 0, emptyList()) { q -> saveInlinedNegatedExprs(q) { iter(this) } }
}

/** The body that the negated expression [e] negates: the body of `not { ... }`, or the expression of `not e`. */
private fun negatedBody(e: Expr): Body = (e.kind as Not).expr.let { (it.kind as? Block)?.body ?: listOf(it) }

/** Writes the residual [queries] of a negation as the support rule `__notN_N_N__`, and saves `not` of it. */
private fun Eval.evalNotPartialSupport(negationId: Long, unknowns: Set<Var>, queries: List<Body>, iter: EvalIter) {
    val name = "__not${queryId}_${index}_${negationId}__"
    val path = listOf(Var("data"), Shared.NAMESPACE, Scalar(rego4k.values.Str(name)))
    val bodyVarsOfQueries = queries.flatMapTo(HashSet()) { bodyVars(it) }
    val args: List<Term> = unknowns.filter { it in bodyVarsOfQueries }.sortedWith(::compareTerms)
    for (q in queries) {
        s.support.insert(path, SupportRule(name, listOf(Var(name)), args.ifEmpty { null }, null, Scalar(Bool.TRUE), q, false))
    }
    val ref = Ref(path[0], path.drop(1))
    val term: Term = if (args.isEmpty()) ref else Call(ref, args)
    val negated = Expr(Not(Expr(TermExpr(term))), expr.with, expr.location)
    saveInlinedNegatedExprs(listOf(negated)) { next(iter) }
}

/** The complement of [e]: `not e` for `e`, and `e` for `not e`. The `with` modifiers stay. */
private fun complement(e: Expr): Expr = when (val k = e.kind) {
    is Not -> k.expr.copy(with = e.with)
    else -> Expr(Not(e.copy(with = emptyList())), e.with, e.location)
}

/** Calls [iter] with the complements of each combination of one expression of each query from [i]. */
private fun complementedProduct(queries: List<Body>, i: Int, current: List<Expr>, iter: (Body) -> Unit) {
    if (i == queries.size) return iter(current)
    for (e in queries[i]) complementedProduct(queries, i + 1, current + complement(e), iter)
}

/**
 * True if the negation of the residual [queries] can be inlined (OPA's `canInlineNegation`): the product of their sizes
 * is at most 16, no expression has a nested ref or call, and each var of an expression that is not negated is [safe].
 */
private fun canInlineNegation(safe: Set<Var>, queries: List<Body>): Boolean {
    var size = 1
    for (q in queries) {
        size *= q.size
        if (size > 16) return false
        for (e in q) {
            if (cannotBeTriviallyNegated(e)) return false
            if (e.kind !is Not) {
                val vars = exprVars(e, refHeads = false, closures = false)
                if (vars.any { it !in safe && it.name != "input" && it.name != "data" }) return false
            }
        }
    }
    return true
}

private fun cannotBeTriviallyNegated(e: Expr): Boolean = when (val k = e.kind) {
    is Not -> cannotBeTriviallyNegated(k.expr)
    is Every -> true
    is TermExpr -> {
        val t = k.term
        when {
            t is Call && Saved.isEquality(e) -> t.args.any(::nestedRefOrCall)
            t is Call -> t.args.any(::hasRefOrCall)
            else -> nestedRefOrCall(t)
        }
    }
    else -> true
}

/** True if [t] has a ref or a call in it, below the head of a ref. */
private fun nestedRefOrCall(t: Term): Boolean = if (t is Ref) t.path.any(::hasRefOrCall) else hasRefOrCall(t)

/** Evaluates `every` (OPA's `evalEvery`). An unknown in the domain or the body saves it, or unrolls a small known domain. */
fun Eval.evalEvery(every: Every, e: Expr, iter: Iter) {
    val domainUnknown = unknown(every.domain, bindings)
    if (domainUnknown || unknownBody(every.body, bindings)) {
        if (!domainUnknown) knownDomain(every)?.let { return unroll(every, it, iter) }
        return saveExpr(plugEvery(every, e), bindings, iter)
    }
    val domain = bindings.plug(every.domain)
    if (arrayItems(domain) == null && setItems(domain) == null && objectEntries(domain) == null) return
    var all = true
    closure(listOf(generator(every))).run { child ->
        if (!all) return@run
        var done = false
        child.closure(every.body).run { done = true }
        if (!done) all = false
    }
    if (all) iter()
}

/** The body that enumerates the domain of [every]: `domain[key] = value`. */
private fun generator(every: Every): Expr {
    val domain = every.domain
    val ref = if (domain is Ref) Ref(domain.head, domain.path + every.key!!) else Ref(domain, listOf(every.key!!))
    return Expr(TermExpr(eq(ref, every.value)))
}

/** The pairs of the keys and values of a known domain of at most 32 items (with the unrolls around it), or null. */
private fun Eval.knownDomain(every: Every): List<Pair<Term, Term>>? {
    val domain = bindings.plug(every.domain)
    val size = arrayItems(domain)?.size ?: setItems(domain)?.size ?: objectEntries(domain)?.size ?: return null
    if (maxOf(size, 1) * maxOf(everyUnrollDiv, 1) > 32) return null
    val pairs = ArrayList<Pair<Term, Term>>()
    closure(listOf(generator(every))).run { child -> pairs += child.bindings.plug(every.key!!) to child.bindings.plug(every.value) }
    return pairs
}

/** Evaluates the body of [every] for each of the [pairs], one after the other in one body. */
private fun Eval.unroll(every: Every, pairs: List<Pair<Term, Term>>, iter: Iter) {
    val body = pairs.flatMap { elementBody(every, it) }
    val child = closure(body)
    child.everyUnrollDiv = maxOf(everyUnrollDiv, 1) * maxOf(pairs.size, 1)
    child.run { iter() }
}

/**
 * The body of [every] for one [pair]: the key and the value vars get the scalars of the pair, or a new var bound to the
 * pair. The local vars of the body get a new suffix, so that each element has its own vars.
 */
private fun Eval.elementBody(every: Every, pair: Pair<Term, Term>): Body {
    s.nextVar++
    val suffix = "__e${s.nextVar}"
    val elem = HashMap<Var, Term>()
    val bind = ArrayList<Expr>()
    for ((t, value) in listOf(every.key!! to pair.first, every.value to pair.second)) {
        if (t !is Var) continue
        if (value is Scalar && value.value.sortOrder <= 3) {
            elem[t] = value
            continue
        }
        val fresh = Var(t.name + suffix)
        elem[t] = fresh
        bind += Expr(TermExpr(eq(fresh, value)))
    }
    val heads = hashSetOf(Var("data"), Var("input"))
    every.body.forEach { e -> ((e.kind as? TermExpr)?.term as? Call)?.op?.head?.let { if (it is Var) heads += it } }
    val rename = { v: Var ->
        elem[v] ?: if (v in heads || bindings.plug(v) != v || unknown(v, bindings)) v else Var(v.name + suffix)
    }
    return bind + every.body.map { transformVars(it, rename) }
}

/** [e] with each var replaced by [f]. */
private fun transformVars(e: Expr, f: (Var) -> Term): Expr = transform(e) { t -> if (t is Var) f(t) else null }

/** The [every] expression [e] with its terms plugged and its closures amended, to save it. */
private fun Eval.plugEvery(every: Every, e: Expr): Expr {
    val plugged = Every(
        every.key?.let { bindings.plugNamespaced(it, caller.bindings) },
        bindings.plugNamespaced(every.value, caller.bindings),
        bindings.plugNamespaced(every.domain, caller.bindings),
        plugBody(every.body),
    )
    return e.copy(kind = plugged)
}

/** The [body] with the terms of each expression plugged and namespaced, and each comprehension amended (OPA's `plugBody`). */
private fun Eval.plugBody(body: Body): Body = body.map { e ->
    when (val k = e.kind) {
        is TermExpr -> {
            val t = k.term
            e.copy(kind = TermExpr(if (t is Call) t.copy(args = t.args.map(::plugTerm)) else plugTerm(t)))
        }
        is Every -> plugEvery(k, e)
        is Not -> e.copy(kind = Not(plugOperand(k.expr)))
        is Logic.And -> e.copy(kind = Logic.And(plugOperand(k.left), plugOperand(k.right)))
        is Logic.Or -> e.copy(kind = Logic.Or(plugOperand(k.left), plugOperand(k.right)))
        else -> e
    }
}

/** The operand [e] of `not` or of `and` or `or`, plugged: the body of a block, or the expression. */
private fun Eval.plugOperand(e: Expr): Expr {
    val block = e.kind as? Block ?: return plugBody(listOf(e)).single()
    return e.copy(kind = Block(plugBody(block.body)))
}

/** The body of the operand [e] of `and` or `or`: the body of a block, or the expression. */
private fun operandBody(e: Expr): Body = (e.kind as? Block)?.body ?: listOf(e)

/**
 * Evaluates `left and right` or `left or right` (OPA's `evalLogicalAnd` and `evalLogicalOr`). An operand with an
 * unknown saves the expression. Each operand is a closure that succeeds at most one time.
 */
fun Eval.evalLogic(logic: Logic, iter: Iter) {
    val left = operandBody(logic.left)
    val right = operandBody(logic.right)
    if (unknownBody(left, bindings) || unknownBody(right, bindings)) return saveExpr(plugBody(listOf(expr)).single(), bindings, iter)
    fun defined(body: Body): Boolean {
        val child = closure(body)
        child.run { child.defined = true }
        return child.defined
    }
    when (logic) {
        is Logic.And -> if (defined(left) && defined(right)) iter()
        is Logic.Or -> if (defined(left) || defined(right)) iter()
    }
}

/**
 * Evaluates `not { ... }` (OPA's `evalNot` of a `not` node with a body). An unknown in the body saves `not { q }` for
 * each residual query `q` of the body. With `--shallow-inlining`, OPA evaluates the body as the expression of a `not`
 * (see [evalNot]), and so does the evaluator.
 */
fun Eval.evalNotBlock(body: Body, iter: Iter) {
    if (!unknownBody(body, bindings)) {
        val child = closure(body)
        child.run { child.defined = true }
        if (!child.defined) iter()
        return
    }
    val saved = ArrayList<Body>()
    s.saveStack.pushQuery(emptyList())
    try {
        closure(body).run { SaveStack.plug(s.saveStack.peek(), caller.bindings).let { if (s.passesTypeCheck(it)) saved += it } }
    } finally {
        s.saveStack.popQuery()
    }
    if (saved.isEmpty()) return iter()
    saveInlinedNegatedExprs(saved.map { Expr(Not(Expr(Block(it)))) }, iter)
}

private fun Eval.plugTerm(t: Term): Term = if (isComprehension(t)) amendComprehension(t, bindings) else bindings.plugNamespaced(t, caller.bindings)
