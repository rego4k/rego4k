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
import rego4k.ast.terms.Term
import rego4k.ast.traversals.collectVars
import rego4k.parser.body

/**
 * Orders the expressions of a body for safety: an expression comes after the expressions that bind its vars.
 * The evaluator then evaluates the body in order, and each var is bound before an expression reads it.
 *
 * The parts are in this package: `Outputs.kt` (the vars that an expression binds), `Unification.kt` (the vars that
 * a unification binds) and `Evaluable.kt`
 * (whether a term can be evaluated with the vars that are bound). [arity] gives the arity of each function, which
 * shows the output argument of a call such as `count(xs, n)`.
 */
internal class Safety(val arity: (String) -> Int?) {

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
        body.forEach { e -> mutableSetOf<String>().also { allVars(e, it) }.forEach { usage.merge(it, 1, Int::plus) } }
        while (remaining.isNotEmpty()) {
            // As in OPA, a pass adds each expression that is safe, in the order of the body. Then the next pass starts.
            val before = out.size
            val pass = remaining.iterator()
            while (pass.hasNext()) {
                val e = pass.next()
                val vars = safeOutputs(e, bound, usage) ?: continue
                pass.remove()
                outputs += vars
                out += e
            }
            if (out.size > before) continue
            val next = withClosuresAsLocal { firstSafe(remaining, bound, usage) }
            if (next == null) {
                val unsafe = mutableSetOf<String>()
                remaining.forEach { allVars(it, unsafe) }
                unsafe.removeAll(bound)
                val name = unsafe.filter { !it.startsWith("$") }.minOrNull() ?: unsafe.minOrNull() ?: "?"
                throw RegoException(RegoException.UNSAFE_VAR, "var ${name.substringBefore('$')} is unsafe", remaining.first().location)
            }
            val (e, vars) = next
            remaining.remove(e)
            outputs += vars
            out += e
        }
        val unsafeInHead = mutableSetOf<String>().also { s -> head.forEach { collectVars(it, s, includeClosures = false) } }.filterNot(bound)
        unsafeInHead.minOrNull()?.let { throw RegoException(RegoException.UNSAFE_VAR, "var ${it.substringBefore('\$')} is unsafe", body.firstOrNull()?.location) }
        return out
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
                val vs = mutableSetOf<String>()
                allVars(e, vs)
                if (vs.all { isBound(it) || (usage[it] ?: 0) <= 1 || it !in bodyLocals }) emptySet() else null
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
                val free = mutableSetOf<String>()
                k.body.forEach { allVars(it, free) }
                if (free.any { !isBound(it) && (usage[it] ?: 0) > 1 }) return null
                refOutputs(k.domain, isBound)
            }
            is TermExpr -> termOutputs(k.term, isBound)
        }
    }

    /** All the vars of [e], in closures and nested bodies too, except the vars that [e] declares. */
    private fun allVars(e: Expr, out: MutableSet<String>) = collectVars(e, out, deep = true, declarations = false)
}
