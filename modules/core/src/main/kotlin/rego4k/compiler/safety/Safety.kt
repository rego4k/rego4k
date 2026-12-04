package rego4k.compiler.safety

import rego4k.errors.RegoException
import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.exprkinds.Block
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.Logic
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.SomeDecl
import rego4k.ast.exprkinds.SomeIn
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.ArrayCompr
import rego4k.ast.terms.ObjectCompr
import rego4k.ast.terms.SetCompr
import rego4k.ast.terms.Term
import rego4k.ast.traversals.collectVars
import rego4k.parser.body
import java.util.IdentityHashMap
import rego4k.optins.Rego4kVolatile

/**
 * Orders the expressions of a body for safety: an expression comes after the expressions that bind its vars.
 * The evaluator then evaluates the body in order, and each var is bound before an expression reads it.
 *
 * The parts are in this package: `Outputs.kt` (the vars that an expression binds), `Unification.kt` (the vars that
 * a unification binds) and `Evaluable.kt`
 * (whether a term can be evaluated with the vars that are bound). [arity] gives the arity of each function, which
 * shows the output argument of a call such as `count(xs, n)`.
 */
@Rego4kVolatile class Safety(val arity: (String) -> Int?) {

    /** The vars that the body uses directly, outside closures, while the compiler reorders the body. A closure that refers to these vars must wait. */
    var bodyLocals: Set<String> = emptySet()
        private set

    /**
     * Returns the expressions of [body] in a safe order, with the vars for which [initiallyBound] is true bound at the start.
     * If no safe order exists, throws an unsafe-var error.
     * Each var of the [head] terms (of a rule or a comprehension) must be bound after the body. If not, it is an unsafe-var error too.
     */
    fun reorder(body: Body, initiallyBound: (String) -> Boolean, head: List<Term>): Body {
        val saved = bodyLocals
        bodyLocals = mutableSetOf<String>().also { s -> body.forEach { collectVars(it, s, deep = false, declarations = true) } }
        try { return order(body, initiallyBound, head) } finally { bodyLocals = saved }
    }

    private fun order(body: Body, initiallyBound: (String) -> Boolean, head: List<Term>): Body {
        // The vars that the expressions of the body bind. The function does not copy the vars that are bound at the start.
        val outputs = mutableSetOf<String>()
        val bound = { v: String -> v in outputs || initiallyBound(v) }
        val remaining = body.toMutableList()
        val out = mutableListOf<Expr>()
        // If more than one expression refers to a var, the var needs an order. Other vars are local to their expression.
        val usage = HashMap<String, Int>()
        body.forEach { e -> allVars(e).forEach { usage.merge(it, 1, Int::plus) } }
        while (remaining.isNotEmpty()) {
            // As in OPA, a pass adds each expression that is safe, in the order of the body. Then the next pass starts.
            val before = out.size
            val pass = remaining.iterator()
            while (pass.hasNext()) {
                val e = pass.next()
                val vars = safeOutputs(e, bound, usage) ?: continue
                pass.remove()
                out += if (unboundOuter.isEmpty()) e else withLateClosuresOrdered(e, bound)
                outputs += vars
            }
            if (out.size > before) continue
            val next = withClosuresAsLocal { firstSafe(remaining, bound, usage) }
            if (next == null) {
                val unsafe = mutableSetOf<String>()
                remaining.forEach { unsafe += allVars(it) }
                unsafe.removeAll(bound)
                val name = unsafe.filter { !it.startsWith("$") }.minOrNull() ?: unsafe.minOrNull() ?: "?"
                throw RegoException(RegoException.UNSAFE_VAR, "var ${name.substringBefore('$')} is unsafe", remaining.first().location)
            }
            val (e, vars) = next
            remaining.remove(e)
            out += withLateClosuresOrdered(e, bound)
            outputs += vars
        }
        val unsafeInHead = mutableSetOf<String>().also { s -> head.forEach { collectVars(it, s, includeClosures = false) } }.filterNot(bound)
        unsafeInHead.minOrNull()?.let { throw RegoException(RegoException.UNSAFE_VAR, "var ${it.substringBefore('\$')} is unsafe", body.firstOrNull()?.location) }
        return out
    }

    /**
     * The vars of the bodies around the body that the order examines now, which are not bound when its closures run.
     * The resolution ordered these closures with the vars bound. See [withLateClosuresOrdered].
     */
    private var unboundOuter: Set<String> = emptySet()

    /**
     * Returns [e] with each closure ordered again if it reads a var that is not bound when it runs. [bound] tells the
     * vars that are bound before [e].
     *
     * The resolution orders the body of a closure with all the vars of the bodies around it bound. If no expression is
     * safe, the order takes an expression with its closures as local (see [withClosuresAsLocal]). Then the evaluator can
     * evaluate a closure before the expression binds its vars. As in OPA, the body of the closure then binds these vars
     * itself, so the order of the body must take them as not bound. A closure in the body of such a closure can read
     * these vars too, so the order of the body examines its closures in the same way ([unboundOuter]).
     *
     * ```rego
     * z := {x: [1][x], "b": [y | y = x; x = 0]}
     * # The evaluator evaluates the comprehension before [1][x], with x not bound. Its body becomes x = 0; y = x.
     * ```
     */
    private fun withLateClosuresOrdered(e: Expr, bound: (String) -> Boolean): Expr = mapClosures(e) { closure ->
        val late = mutableSetOf<String>().also { collectVars(closure, it, includeClosures = true) }
            .filterTo(mutableSetOf()) { (it in bodyLocals || it in unboundOuter) && !bound(it) }
        if (late.isEmpty()) closure else {
            val saved = unboundOuter
            unboundOuter = late
            try {
                when (closure) {
                    is ArrayCompr -> closure.copy(body = reorder(closure.body, bound, listOf(closure.head)))
                    is SetCompr -> closure.copy(body = reorder(closure.body, bound, listOf(closure.head)))
                    is ObjectCompr -> closure.copy(body = reorder(closure.body, bound, listOf(closure.key, closure.value)))
                    else -> closure
                }
            } finally { unboundOuter = saved }
        }
    }

    /** The first expression of [remaining] that is safe (see [safeOutputs]), and the vars that it binds. */
    private fun firstSafe(remaining: List<Expr>, isBound: (String) -> Boolean, usage: Map<String, Int>): Pair<Expr, Set<String>>? =
        remaining.firstNotNullOfOrNull { e -> safeOutputs(e, isBound, usage)?.let { e to it } }

    /**
     * Runs [f] with no body locals: each var of a closure or a nested body is then local to it. The order uses this only
     * if no expression is safe otherwise. OPA's check ([rego4k.compiler.checks.safevars.UnsafeVars]) accepted the body
     * before. Thus OPA has an order, for example for a closure that binds the vars of its own expression in a query:
     * `[1 | data.d[x]] < input[x]`. As in OPA, the closure is evaluated with its vars unbound.
     */
    private fun <T> withClosuresAsLocal(f: () -> T): T {
        val saved = bodyLocals
        bodyLocals = emptySet()
        try { return f() } finally { bodyLocals = saved }
    }

    /**
     * If [e] can be evaluated with the vars for which [isBound] is true, returns the vars that [e] binds. If not, returns null.
     * [usage] counts the expressions that refer to each var.
     */
    private fun safeOutputs(e: Expr, isBound: (String) -> Boolean, usage: Map<String, Int>): Set<String>? {
        for (w in e.with) if (!evaluable(w.value, isBound) && !namesFunction(w.value)) return null
        return when (val k = e.kind) {
            is Not, is Block, is Logic -> {
                // Each var must be bound, or local: no other expression uses it, or it is local to a closure.
                if (allVars(e).all { isBound(it) || (usage[it] ?: 0) <= 1 || it !in bodyLocals }) emptySet() else null
            }
            is SomeDecl -> emptySet()
            is SomeIn -> {
                if (!evaluable(k.collection, isBound)) return null
                val refs = refOutputs(k.collection, isBound)
                val afterRefs = { v: String -> v in refs || isBound(v) }
                val out = mutableSetOf<String>()
                k.key?.let { unifyOutputs(it, afterRefs, out) ?: return null }
                unifyOutputs(k.value, afterRefs, out) ?: return null
                refs + out
            }
            is Every -> {
                if (!evaluable(k.domain, isBound)) return null
                if (k.body.any { b -> allVars(b).any { !isBound(it) && (usage[it] ?: 0) > 1 } }) return null
                refOutputs(k.domain, isBound)
            }
            is TermExpr -> termOutputs(k.term, isBound)
        }
    }

    /**
     * All the vars of each expression that [allVars] examined. The resolution orders a nested body (an operand of `and`
     * or `or`, a `not { }` body, a block) before the body around it, and the expression around it holds the same
     * expressions. Thus the order walks each nested body only one time, and not again for each body around it.
     */
    private val exprVars = IdentityHashMap<Expr, Set<String>>()

    /**
     * All the vars of [e], in closures and nested bodies too, except the vars that [e] declares. It is deep-recursive, so
     * 10000 levels of `or` do not overflow the stack.
     */
    private val allVars: DeepRecursiveFunction<Expr, Set<String>> = DeepRecursiveFunction { e ->
        exprVars[e] ?: mutableSetOf<String>().also { out ->
            val nested = when (val k = e.kind) {
                is Logic -> listOf(k.left, k.right)
                is Not -> listOf(k.expr)
                is Block -> k.body
                is TermExpr, is SomeDecl, is SomeIn, is Every -> null
            }
            if (nested == null) collectVars(e, out, deep = true, declarations = false) else {
                nested.forEach { out += callRecursive(it) }
                e.with.forEach { collectVars(it.value, out, includeClosures = true) }
            }
            exprVars[e] = out
        }
    }
}
