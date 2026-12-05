package rego4k.partial.copypropagation

import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.With
import rego4k.ast.exprkinds.Block
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.ArrayCompr
import rego4k.ast.terms.ArrayTerm
import rego4k.ast.terms.ObjectTerm
import rego4k.ast.terms.SetTerm
import rego4k.ast.terms.Call
import rego4k.ast.terms.ObjectCompr
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.SetCompr
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.compiler.checks.safevars.vars.outputVars
import rego4k.compiler.checks.safevars.vars.safetyVars
import rego4k.partial.terms.arrayItems
import rego4k.partial.terms.compareTerms
import rego4k.partial.terms.hasPrefix
import rego4k.partial.terms.isConstant
import rego4k.partial.terms.isGround
import rego4k.partial.terms.joined
import rego4k.partial.terms.objectEntries
import rego4k.partial.terms.setItems
import rego4k.partial.terms.termVars
import rego4k.partial.terms.terms
import rego4k.partial.terms.transform
import rego4k.partial.terms.walkRefs
import rego4k.values.Arr
import rego4k.values.Bool
import rego4k.values.Obj
import rego4k.values.SetV

/**
 * OPA's copy propagation of the residual queries (`copypropagation.CopyPropagator`): it removes the vars that only
 * carry a value, and puts the value in their place. `__local0__ = input.x; gt(__local0__, 1)` becomes
 * `gt(input.x, 1)`. The [livevars] stay in the result. [arity] gives the number of args of a function or a builtin.
 * If [ensureNonEmptyBody] is true, an empty result is `true`.
 *
 * One propagator serves the residual queries of one partial evaluation, so the names of its placeholders
 * (`__localcpN__`) do not repeat.
 */
class CopyPropagator @JvmOverloads constructor(private val livevars: Set<Var>, private val arity: (String) -> Int?, private val ensureNonEmptyBody: Boolean = false) {
    private val sorted = livevars.sortedBy { it.name }
    private var nextLocal = 0

    /** The vars that keep a ref for its definedness. They occur nowhere else, so their binding becomes the ref alone. */
    private val placeholders = HashSet<Var>()

    fun apply(query: Body): Body {
        val uf = disjointSets(query) ?: return query
        val headvars = HashSet<Var>()
        query.forEach { e ->
            walkRefs(e) { r ->
                val v = r.head as? Var ?: return@walkRefs
                val root = uf.find(v)
                if (root != null) {
                    root.constant = null
                    headvars += root.key
                } else {
                    headvars += v
                }
            }
        }
        val removed = LinkedHashMap<Var, Term>()
        val result = ArrayList<Expr>()
        for (expr in query) {
            val ctx = Context(removed, uf, expr.kind.let { it is Not && it.expr.kind !is Block }, headvars)
            val plugged = notBody(plugBindings(ctx, expr), uf, removed)
            if (updateBindings(ctx, plugged)) result += plugged
        }
        for (v in sorted) {
            val root = uf.find(v) ?: continue
            val constant = root.constant
            val b = removed[root.key]
            when {
                constant != null -> result += Expr(TermExpr(eq(v, constant)))
                b != null -> result += Expr(TermExpr(eq(v, b)))
                root.key != v -> result += Expr(TermExpr(eq(v, root.key)))
            }
        }
        val safe = HashSet<String>().apply { add("input"); add("data"); livevars.forEach { add(it.name) } }
        safe += outputVarsOfBody(result, safe)
        val unsafe = result.flatMapTo(HashSet()) { safetyVars(it) }.apply { removeAll(safe) }
        for ((k, v) in removed.entries.sortedWith { a, b -> compareTerms(b.key, a.key) }) {
            val removedEq = Expr(TermExpr(eq(k, v)))
            val outputs = outputVars(collectionTerms(removedEq), safe::contains, arity)
            val providesSafety = unsafe.any { it in outputs }
            if (providesSafety) unsafe.removeAll(outputs)
            val safeVarRef = v is Ref && v.path.isEmpty() && (v.head as? Var)?.name in safe
            if (providesSafety || (!safeVarRef && !containedIn(v, result))) {
                result += placeholderRef(k, v) ?: removedEq
                safe += outputs
            }
        }
        if (unsafe.isNotEmpty()) return query
        if (ensureNonEmptyBody && result.isEmpty()) result += GENERATED_TRUE
        return result
    }

    /**
     * [e] with the body of a `not { }` propagated by itself, after the plug of the outer bindings. The vars of the body
     * that are live, or that the outer query binds, stay.
     */
    private fun notBody(e: Expr, uf: UnionFind, removed: Map<Var, Term>): Expr {
        val not = e.kind as? Not ?: return e
        val block = not.expr.kind as? Block ?: return e
        val vars = block.body.flatMapTo(HashSet()) { safetyVars(it) }.map(::Var)
        val live = vars.filterTo(HashSet()) { it in livevars || uf.find(it) != null || it in removed }
        val body = CopyPropagator(live, arity, ensureNonEmptyBody = true).apply(block.body)
        return e.copy(kind = Not(not.expr.copy(kind = Block(body))))
    }

    /** The state of the plug of one expression. */
    private class Context(val removed: Map<Var, Term>, val uf: UnionFind, val negated: Boolean, val headvars: Set<Var>)

    private fun plugBindings(ctx: Context, e: Expr): Expr = transform(e) { t ->
        when (t) {
            is Var -> plugVar(ctx, t)
            is Ref -> plugRef(ctx, t)
            else -> null
        }
    }

    private fun plugVar(ctx: Context, v: Var): Term {
        val result = ctx.uf.find(v)?.value() ?: v
        if (result !is Var) return result
        val b = ctx.removed[result] ?: return result
        if (ctx.negated && !isGround(b)) return result
        if (result in termVars(b)) return result
        return b
    }

    private fun plugRef(ctx: Context, r: Ref): Term {
        var head = r.head
        if (head is Var) ctx.uf.find(head)?.let { head = it.value() }
        val b = (head as? Var)?.let { ctx.removed[it] }
        if (b != null && (!ctx.negated || isGround(b))) return joined(b, r.path)
        return Ref(head, r.path, r.location)
    }

    /** Removes [e] from the result if its binding moves into the other expressions. Returns true to keep [e]. */
    private fun updateBindings(ctx: Context, e: Expr): Boolean {
        if (ctx.negated || e.with.isNotEmpty()) return true
        val t = (e.kind as? TermExpr)?.term ?: return true
        val removed = ctx.removed as MutableMap<Var, Term>
        if (t is Call && t.opName == "eq" && t.args.size == 2) {
            val (a, b) = t.args
            if (a == b) {
                if (livevarRef(a)) removed[placeholder()] = a
                return false
            }
            val binding = bindingOf(a, b) ?: bindingOf(b, a)
            if (binding != null) {
                removed[binding.first] = binding.second
                return false
            }
        } else if (t is Call && arity(t.opName) == t.args.size - 1) {
            val output = t.args.last()
            if (output is Var && output !in livevars && output !in ctx.headvars) {
                removed[output] = Call(t.op, t.args.dropLast(1))
                return false
            }
        }
        return !isNoop(t)
    }

    /** `a = b` as a binding to remove: [a] is a var that is not live, and [b] is a ref or a call. */
    private fun bindingOf(a: Term, b: Term): Pair<Var, Term>? =
        if (a is Var && a !in livevars && (b is Ref || b is Call)) a to b else null

    private fun livevarRef(a: Term) = a is Ref && sorted.any { it == a.head }

    private fun placeholder(): Var = Var("__localcp${nextLocal++}__").also { placeholders += it }

    private fun placeholderRef(k: Var, v: Term): Expr? = if (k in placeholders && v is Ref) Expr(TermExpr(v)) else null

    /**
     * [e] with each ground array, set and object as a term of its items. The partial evaluator holds a ground collection
     * as a [Scalar], but the safety check of the compiler unifies only collection terms: `["a"] = [x]` binds `x`.
     */
    private fun collectionTerms(e: Expr): Expr {
        val kind = (e.kind as? TermExpr)?.let { TermExpr(collectionTerms(it.term)) } ?: e.kind
        return e.copy(kind = kind, with = e.with.map { With(it.target, collectionTerms(it.value)) })
    }

    private fun collectionTerms(t: Term): Term = when (t) {
        is Scalar -> when (val v = t.value) {
            is Arr -> ArrayTerm(v.items.map { collectionTerms(Scalar(it)) }, t.location)
            is SetV -> SetTerm(v.map { collectionTerms(Scalar(it)) }, t.location)
            is Obj -> ObjectTerm(v.entries.map { (k, x) -> collectionTerms(Scalar(k)) to collectionTerms(Scalar(x)) }, t.location)
            else -> t
        }
        is Call -> t.copy(args = t.args.map(::collectionTerms))
        is Ref -> Ref(collectionTerms(t.head), t.path.map(::collectionTerms), t.location)
        is ArrayTerm -> ArrayTerm(t.items.map(::collectionTerms), t.location)
        is SetTerm -> SetTerm(t.items.map(::collectionTerms), t.location)
        is ObjectTerm -> ObjectTerm(t.entries.map { (k, x) -> collectionTerms(k) to collectionTerms(x) }, t.location)
        else -> t
    }

    /** The vars that [body] binds after the [safe] vars (OPA's `OutputVarsFromBody`). */
    private fun outputVarsOfBody(body: Body, safe: Set<String>): Set<String> {
        val o = HashSet(safe)
        body.forEach { o += outputVars(collectionTerms(it), o::contains, arity) }
        return o - safe
    }

    /** The unifications of vars with vars and with constants of [query], as disjoint sets, or null for a contradiction. */
    private fun disjointSets(query: Body): UnionFind? {
        val uf = UnionFind { r1, r2 -> if (r1.key in livevars) r1 to r2 else r2 to r1 }
        for (e in query) {
            val t = (e.kind as? TermExpr)?.term as? Call ?: continue
            if (t.opName != "eq" || t.args.size != 2 || e.with.isNotEmpty()) continue
            val (a, b) = t.args
            when {
                a is Var && b is Var -> uf.merge(a, b) ?: return null
                a is Var && isConstant(b) -> if (!uf.makeSet(a).setConstant(b)) return null
                b is Var && isConstant(a) -> if (!uf.makeSet(b).setConstant(a)) return null
            }
        }
        return uf
    }

    companion object {
        /** The expression `true` that the propagator makes for an empty body. OPA marks it as generated. */
        val GENERATED_TRUE = Expr(TermExpr(Scalar(Bool.TRUE)), generated = true)

        private fun eq(a: Term, b: Term) = Call(Ref(Var("eq"), emptyList()), listOf(a, b))

        /** True if [t] does nothing: `x == x`, or a constant that is not `false`. */
        private fun isNoop(t: Term): Boolean = when {
            t is Call -> t.opName == "equal" && t.args.size == 2 && t.args[0] == t.args[1]
            isConstant(t) -> t != Scalar(Bool.FALSE)
            else -> false
        }

        /** True if [value] occurs in [body], outside closures. A ref also occurs if a ref of the body starts with it. */
        private fun containedIn(value: Term, body: Body): Boolean = body.any { e -> exprTerms(e).any { occurs(value, it) } }

        private fun occurs(value: Term, t: Term): Boolean {
            if (t is Ref && value is Ref) { if (t.hasPrefix(value.terms())) return true } else if (t == value) return true
            return when (t) {
                is Ref -> t.terms().any { occurs(value, it) }
                is Call -> (listOf<Term>(t.op) + t.args).any { occurs(value, it) }
                is ArrayCompr, is SetCompr, is ObjectCompr -> false
                else -> (arrayItems(t) ?: setItems(t) ?: objectEntries(t)?.flatMap { listOf(it.first, it.second) }).orEmpty()
                    .filter { t !is Scalar }.any { occurs(value, it) }
            }
        }

        /** The terms of [e] that [containedIn] walks: the operator and the args of a call, a term, or the terms of `every` without its body. */
        private fun exprTerms(e: Expr): List<Term> = when (val k = e.kind) {
            is TermExpr -> listOf(k.term)
            is Not -> exprTerms(k.expr)
            is Every -> listOfNotNull(k.key, k.value, k.domain)
            else -> emptyList()
        } + e.with.flatMap { listOf(it.target, it.value) }
    }
}
