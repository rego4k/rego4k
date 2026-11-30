package rego4k.compiler.checks

import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.Rule
import rego4k.ast.exprkinds.Block
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.Logic
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.SomeDecl
import rego4k.ast.exprkinds.SomeIn
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.*
import rego4k.errors.RegoException
import java.util.IdentityHashMap

/**
 * OPA's safety check of rules and queries (`reorderBodyForSafety` and `checkSafetyRuleHeads` in OPA's compiler).
 * A var is safe if an expression binds it before an expression reads it. The check gives OPA's errors, but it does not order
 * the body: the resolution orders it later (`compiler/resolution/` and `compiler/safety/`). The check examines a rule as
 * the parser gives it, after the rewrites of [Expansion]. [globals] are the names of the rules and the imports of the module.
 *
 * The check finds an order in passes. In each pass, it adds each expression whose vars are safe, and the vars that
 * the expression binds become safe. When a pass adds nothing, the vars of the remaining expressions are unsafe.
 * Then the check examines each closure with the vars of the expressions before it.
 * [arity] gives the number of args of a function by its full name, or null for an unknown function.
 */
internal class UnsafeVars(private val globals: Map<String, Ref>, private val arity: (String) -> Int?) {

    /**
     * The errors of the vars in the head of one branch of [rule]: each var of the head must occur in the body
     * outside closures and outside `not`, `and` and `or`, or in the parameters.
     */
    fun checkHead(rule: Rule.Defined): List<RegoException> {
        val (body, headTerms) = Expansion(globals).rule(rule)
        val known = mutableSetOf<String>()
        rule.head.args?.forEach { allVars(it, known) }
        body.forEach { e -> if (e.kind is Not || e.kind is Logic) e.with.forEach { withVars(it, arity, known) } else safetyVars(e, arity, known) }
        val headVars = mutableSetOf<String>().also { s -> headTerms.forEach { headVars(it, s) } }
        return (headVars - known - RESERVED).filterNot { isGenerated(it) }.sorted()
            .map { RegoException(RegoException.UNSAFE_VAR, "var ${displayName(it)} is unsafe", rule.location) }
    }

    /** The errors of the body of one branch of [rule]: the vars of its parameters are safe. */
    fun check(rule: Rule.Defined): List<RegoException> {
        val args = mutableSetOf<String>().also { s -> rule.head.args?.forEach { allVars(it, s) } }.filterNot { isWildcard(it) }
        return errors(reorder(RESERVED + args, Expansion(globals).rule(rule).first))
    }

    /** The errors of a query. */
    fun check(query: Body): List<RegoException> = errors(reorder(RESERVED, Expansion(globals).query(query)))

    /** The unsafe vars of each expression of [body], and of the expressions of its closures. */
    private fun reorder(globals: Set<String>, body: Body): IdentityHashMap<Expr, MutableSet<String>> {
        val bodyVars = mutableSetOf<String>().also { s -> body.forEach { safetyVars(it, arity, s) } }
        val safe = bodyVars.filterTo(mutableSetOf()) { it in globals }
        val unsafe = IdentityHashMap<Expr, MutableSet<String>>()
        body.forEach { e -> (safetyVars(e, arity) - safe).takeIf { it.isNotEmpty() }?.let { unsafe[e] = it.toMutableSet() } }

        val reordered = mutableListOf<Expr>()
        val added = IdentityHashMap<Expr, Unit>()
        do {
            val n = reordered.size
            for (e in body) {
                if (e in added) continue
                val ovs = outputVars(e, safe, arity)
                val cv = closureVars(e).filter { it in bodyVars && it !in globals }.toSet()
                // A closure must not read a var before the expressions that bind it.
                if (cv.isNotEmpty()) {
                    val ob = reordered.fold(safe.toSet()) { o, x -> o + outputVars(x, o, arity) } - safe
                    val uv = cv - ob
                    if (uv.isNotEmpty()) {
                        if (uv == ovs) continue
                        unsafe[e] = uv.toMutableSet()
                    }
                }
                unsafe[e]?.removeAll { it in ovs || it in safe }
                if (unsafe[e].isNullOrEmpty()) {
                    unsafe.remove(e)
                    reordered += e
                    added[e] = Unit
                    safe += ovs
                }
            }
        } while (reordered.size > n)

        val closureGlobals = globals.toMutableSet()
        reordered.forEachIndexed { i, e ->
            if (i > 0) safetyVars(reordered[i - 1], arity, closureGlobals)
            Closures(e, closureGlobals, unsafe).visit(e)
        }
        return unsafe
    }

    /** The check of the closures of [current], the expression of a body. The vars of [globals] are safe in them. */
    private inner class Closures(val current: Expr, val globals: MutableSet<String>, val unsafe: IdentityHashMap<Expr, MutableSet<String>>) {
        fun visit(e: Expr) {
            val k = e.kind
            when {
                k is Every -> { listOfNotNull(k.key, k.value).forEach { allVars(it, globals) }; nested(emptySet(), k.body) }
                k is Block -> nested(emptySet(), k.body)
                k is Not -> k.expr.kind.let { inner -> if (inner is Block) nested(emptySet(), inner.body) else visit(k.expr) }
                k is Logic -> listOf(k.left, k.right).forEach { op ->
                    val kind = op.kind
                    nested(emptySet(), if (kind is Block) kind.body else listOf(op))
                }
                k is TermExpr -> visit(k.term)
                k is SomeIn -> listOfNotNull(k.key, k.value, k.collection).forEach(::visit)
                k is SomeDecl -> {}
            }
            if (k !is Every && k !is Logic) e.with.forEach { visit(it.target); visit(it.value) }
        }

        private fun visit(t: Term) {
            when (t) {
                is Var, is Scalar -> {}
                is Ref -> { visit(t.head); t.path.forEach(::visit) }
                is ArrayTerm -> t.items.forEach(::visit)
                is SetTerm -> t.items.forEach(::visit)
                is ObjectTerm -> t.entries.forEach { visit(it.first); visit(it.second) }
                is Call -> { visit(t.op); t.args.forEach(::visit) }
                is TemplateString -> t.parts.forEach { if (it is Term) visit(it); if (it is Expr) visit(it) }
                is ArrayCompr -> nested(allVars(t.head), t.body)
                is SetCompr -> nested(allVars(t.head), t.body)
                is ObjectCompr -> nested(allVars(t.key) + allVars(t.value), t.body)
            }
        }

        /** Examines a closure [body]. The vars of its head [headVars] must occur in the body or be safe outside it. */
        private fun nested(headVars: Set<String>, body: Body) {
            val known = mutableSetOf<String>().also { s -> body.forEach { safetyVars(it, arity, s) } } + globals
            (headVars - known).takeIf { it.isNotEmpty() }?.let { unsafe.getOrPut(current) { mutableSetOf() } += it }
            reorder(globals.toSet(), body).forEach { (e, vs) -> unsafe.getOrPut(e) { mutableSetOf() } += vs }
        }
    }

    /**
     * The errors for the unsafe vars, as OPA reports them. If an unsafe var is not on the left side of `:=`, the vars on
     * the left side of `:=` are not reported. A generated var is not reported. If only generated vars are unsafe,
     * the error tells which expression is unsafe.
     */
    private fun errors(unsafe: Map<Expr, Set<String>>): List<RegoException> {
        val lhs = unsafe.keys.mapNotNull { (it.kind as? TermExpr)?.term as? Call }.filter { it.opName == "assign" }
            .flatMap { allVars(it.args[0]) }.toSet()
        val pairs = unsafe.flatMap { (e, vs) -> vs.map { e to it } }
        val hasOther = pairs.any { (_, v) -> !isGenerated(v) && v !in lhs }
        val named = pairs.filter { (_, v) -> !isGenerated(v) && !(hasOther && v in lhs) }
            .map { (e, v) -> RegoException(RegoException.UNSAFE_VAR, "var ${displayName(v)} is unsafe", e.location) }
        if (named.isNotEmpty()) return named
        return unsafe.keys.map { RegoException(RegoException.UNSAFE_VAR, "expression is unsafe", it.location) }
    }

    private companion object {
        val RESERVED = setOf("input", "data")
    }
}

/** The vars of a head term that stays in the head. */
private fun headVars(t: Term, out: MutableSet<String>) {
    when (t) {
        is Var -> out += t.name
        is ArrayTerm -> t.items.forEach { headVars(it, out) }
        is SetTerm -> t.items.forEach { headVars(it, out) }
        is ObjectTerm -> t.entries.forEach { headVars(it.first, out); headVars(it.second, out) }
        else -> {}
    }
}

private fun isWildcard(name: String) = name == "_" || name.startsWith("\$_")

/** A var that the compiler made, for example a lifted function parameter (`$arg0`). A wildcard is not generated. */
private fun isGenerated(name: String) = name.startsWith("$") && !isWildcard(name)

/** The name of a var in an error: `_` for a wildcard, and the name without the unique suffix of a nested local (`x$3` is `x`). */
private fun displayName(name: String) = if (isWildcard(name)) "_" else name.substringBefore('$')
