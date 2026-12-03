package rego4k.compiler.checks.safevars

import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.With
import rego4k.ast.Rule
import rego4k.ast.exprkinds.Block
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.Logic
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.SomeDecl
import rego4k.ast.exprkinds.SomeIn
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.*
import rego4k.trampolines.Trampoline
import rego4k.trampolines.checkpoint
import rego4k.ast.traversals.walk
import rego4k.errors.RegoException
import java.util.IdentityHashMap
import rego4k.ast.traversals.or
import rego4k.optins.Rego4kVolatile
import rego4k.compiler.checks.safevars.vars.ExprVars
import rego4k.compiler.checks.safevars.vars.allVars
import rego4k.compiler.checks.safevars.vars.outputVars
import rego4k.compiler.checks.safevars.vars.withVars
import rego4k.compiler.checks.safevars.vars.safetyVars

/**
 * OPA's safety check of rules and queries (`reorderBodyForSafety` and `checkSafetyRuleHeads` in OPA's compiler).
 * A var is safe if an expression binds it before an expression reads it. The check examines a rule or a query after
 * the rewrites of [Expansion]. It gives OPA's errors and OPA's order of the expressions. The type checker uses this order.
 * rego4k evaluates another form of the rule, which the resolution orders (`compiler/resolution/` and `compiler/safety/`).
 *
 * The check finds an order in passes. In each pass, it adds each expression whose vars are safe, and the vars that
 * the expression binds become safe. When a pass adds nothing, the vars of the remaining expressions are unsafe.
 * Then the check examines each closure with the vars of the expressions before it.
 * [arity] gives the number of args of a function by its full name, or null for an unknown function.
 */
@Rego4kVolatile class UnsafeVars(private val arity: (String) -> Int?) {

    /** A body in OPA's order, with its closures in order too, and the [errors] for its unsafe vars. */
    class Checked(val body: Body, val errors: List<RegoException>)

    /** The result of [reorder]: the expressions in order, and the unsafe vars of each expression. */
    private class Ordered(val body: Body, val unsafe: IdentityHashMap<Expr, MutableSet<String>>)

    /**
     * The errors of the vars in the head of an expanded branch of a rule: each var of the head must occur in the body
     * outside closures and outside `not`, `and` and `or`, or in the parameters. As in OPA, the head var of a ref in a
     * parameter is a var of the head, and the parameters do not bind it: `f(input.k)` has the unsafe var `input`.
     */
    fun checkHead(rule: Rule.Defined): List<RegoException> {
        val known = argVars(rule)
        rule.body.forEach { e -> if (e.kind is Not || e.kind is Logic) e.with.forEach { withVars(it, known) } else safetyVars(e, known) }
        val headVars = mutableSetOf<String>().also { s -> (rule.head.ref.path + listOfNotNull(rule.head.key, rule.head.value)).forEach { headVars(it, s) } }
        rule.head.args?.forEach { refHeadVars(it, headVars) }
        return (headVars - known - RESERVED).filterNot { isGeneratedVar(it) }.sorted()
            .map { RegoException(RegoException.UNSAFE_VAR, "var ${displayName(it)} is unsafe", rule.location) }
    }

    /** The body of an expanded branch of a rule: the vars of its parameters are safe. */
    fun check(rule: Rule.Defined): Checked {
        val args = argVars(rule).filterNot { isWildcard(it) }
        return checked(Trampoline.run { reorder((RESERVED + args)::contains, rule.body, ExprVars()) })
    }

    /** An expanded query. */
    fun check(query: Body): Checked = checked(Trampoline.run { reorder(RESERVED::contains, query, ExprVars()) })

    private fun checked(ordered: Ordered) = Checked(ordered.body, errors(ordered.unsafe))

    /**
     * The expressions of [body] in a safe order, and the unsafe vars of each expression and of the expressions of its
     * closures. [isGlobal] tells the vars that are safe at the start. The function does not copy the set of the safe vars
     * for each expression or each closure, so that its time grows linearly with the length of the body. [exprVars] keeps
     * the vars of the expressions of the whole check, so that a nested body is not walked again for each body around it.
     */
    private suspend fun reorder(isGlobal: (String) -> Boolean, body: Body, exprVars: ExprVars): Ordered {
        checkpoint()
        val bodyVars = mutableSetOf<String>().also { s -> body.forEach { s += exprVars.safetyVars(it) } }
        val safe = bodyVars.filterTo(mutableSetOf(), isGlobal)
        val unsafe = IdentityHashMap<Expr, MutableSet<String>>()
        body.forEach { e -> (exprVars.safetyVars(e) - safe).takeIf { it.isNotEmpty() }?.let { unsafe[e] = it.toMutableSet() } }

        val reordered = mutableListOf<Expr>()
        val added = IdentityHashMap<Expr, Unit>()
        // The expressions of `reordered` with a safety var that is not safe.
        val partlySafe = mutableListOf<Expr>()

        /**
         * The vars that the expressions of `reordered` bind with the `safe` vars, without the `safe` vars
         * (`outputVarsForBody` in OPA). [outputVars] gives only safety vars of an expression. Thus only an expression of
         * `partlySafe` can bind a var that is not safe, and if there is none, the result is empty.
         */
        fun reorderedOutputs(): Set<String> {
            partlySafe.removeAll { r -> exprVars.safetyVars(r).all { it in safe } }
            if (partlySafe.isEmpty()) return emptySet()
            val outputs = safe.toMutableSet()
            reordered.forEach { outputs += outputVars(it, outputs::contains, arity) }
            return outputs - safe
        }

        do {
            val n = reordered.size
            for (e in body) {
                if (e in added) continue
                val ovs = outputVars(e, safe::contains, arity)
                val cv = exprVars.closureVars(e).filter { it in bodyVars && !isGlobal(it) }.toSet()
                // A closure must not read a var before the expressions that bind it.
                if (cv.isNotEmpty()) {
                    val uv = cv - reorderedOutputs()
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
                    if (!exprVars.safetyVars(e).all { it in safe }) partlySafe += e
                }
            }
        } while (reordered.size > n)

        // The vars that become safe in the closures of each expression, in addition to the globals.
        val closureGlobals = mutableSetOf<String>()
        val ordered = reordered.mapIndexed { i, e ->
            if (i > 0) closureGlobals += exprVars.safetyVars(reordered[i - 1])
            with(Closures(e, isGlobal.or { it in closureGlobals }, closureGlobals, unsafe, exprVars)) { expr(e) }
        }
        return Ordered(ordered + body.filter { it !in added }, unsafe)
    }

    /**
     * The check of the closures of [current], the expression of a body. The vars for which [isGlobal] is true are safe
     * in them. A var of [globals] is safe in them too, and an `every` adds its key and value vars to it. It gives the
     * expression with its closures in order.
     */
    private inner class Closures(
        val current: Expr,
        val isGlobal: (String) -> Boolean,
        val globals: MutableSet<String>,
        val unsafe: IdentityHashMap<Expr, MutableSet<String>>,
        val exprVars: ExprVars,
    ) {
        suspend fun expr(e: Expr): Expr = when (val k = e.kind) {
            is Every -> {
                listOfNotNull(k.key, k.value).forEach { allVars(it, globals) }
                e.copy(kind = k.copy(body = nested(emptySet(), k.body)))
            }
            is Block -> e.copy(kind = Block(nested(emptySet(), k.body)))
            is Not -> when (val inner = k.expr.kind) {
                is Block -> e.copy(kind = Not(k.expr.copy(kind = Block(nested(emptySet(), inner.body)))))
                else -> e.copy(kind = Not(expr(k.expr)))
            }
            is Logic -> {
                suspend fun operand(op: Expr) = when (val kind = op.kind) {
                    is Block -> op.copy(kind = Block(nested(emptySet(), kind.body)))
                    else -> nested(emptySet(), listOf(op)).single()
                }
                e.copy(kind = when (k) {
                    is Logic.And -> Logic.And(operand(k.left), operand(k.right))
                    is Logic.Or -> Logic.Or(operand(k.left), operand(k.right))
                })
            }
            is TermExpr -> e.copy(kind = TermExpr(term(k.term)), with = e.with.map { With(it.target, term(it.value)) })
            is SomeIn, is SomeDecl -> e
        }

        /** [t] with its closures in order. The function does a checkpoint of the trampoline, so a deep term does not overflow the stack. */
        private suspend fun term(t: Term): Term {
            checkpoint()
            return when (t) {
                is Var, is Scalar -> t
                is Ref -> Ref(term(t.head), t.path.map { term(it) })
                is ArrayTerm -> ArrayTerm(t.items.map { term(it) })
                is SetTerm -> SetTerm(t.items.map { term(it) })
                is ObjectTerm -> ObjectTerm(t.entries.map { (k, v) -> term(k) to term(v) })
                is Call -> Call(t.op, t.args.map { term(it) }, t.location)
                is TemplateString -> TemplateString(t.parts.map { if (it is Term) term(it) else if (it is Expr) expr(it) else it })
                is ArrayCompr -> t.copy(body = nested(allVars(t.head), t.body))
                is SetCompr -> t.copy(body = nested(allVars(t.head), t.body))
                is ObjectCompr -> t.copy(body = nested(allVars(t.key) + allVars(t.value), t.body))
            }
        }

        /** Examines and orders a closure [body]. The vars of its head [headVars] must occur in the body or be safe outside it. */
        private suspend fun nested(headVars: Set<String>, body: Body): Body {
            val inBody = mutableSetOf<String>().also { s -> body.forEach { s += exprVars.safetyVars(it) } }
            headVars.filter { it !in inBody && !isGlobal(it) }.takeIf { it.isNotEmpty() }?.let { unsafe.getOrPut(current) { mutableSetOf() } += it }
            val ordered = reorder(isGlobal, body, exprVars)
            ordered.unsafe.forEach { (e, vs) -> unsafe.getOrPut(e) { mutableSetOf() } += vs }
            return ordered.body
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
        val hasOther = pairs.any { (_, v) -> !isGeneratedVar(v) && v !in lhs }
        val named = pairs.filter { (_, v) -> !isGeneratedVar(v) && !(hasOther && v in lhs) }
            .map { (e, v) -> RegoException(RegoException.UNSAFE_VAR, "var ${displayName(v)} is unsafe", e.location) }
        if (named.isNotEmpty()) return named
        return unsafe.keys.map { RegoException(RegoException.UNSAFE_VAR, "expression is unsafe", it.location) }
    }

    companion object {
        /** The names of the documents. They are always safe. */
        val RESERVED = setOf("input", "data")
    }
}

/** The vars of a head term that stays in the head. */
private fun headVars(t: Term, out: MutableSet<String>) = walk(t) { part ->
    when (part) {
        is Var -> { out += part.name; emptyList() }
        is ArrayTerm -> part.items
        is SetTerm -> part.items
        is ObjectTerm -> part.entries.flatMap { it.toList() }
        else -> emptyList()
    }
}

/** The vars that the parameters of [rule] bind: each var of a parameter, except the head var of a ref. */
private fun argVars(rule: Rule.Defined): MutableSet<String> = mutableSetOf<String>().also { s -> rule.head.args?.forEach { argVars(it, s) } }

private fun argVars(t: Term, out: MutableSet<String>) = walk(t) { part ->
    when (part) {
        is Var -> { out += part.name; emptyList() }
        is Ref -> part.path
        is ArrayTerm -> part.items
        is SetTerm -> part.items
        is ObjectTerm -> part.entries.flatMap { it.toList() }
        else -> { out += allVars(part); emptyList() }
    }
}

/** The head vars of the refs in [t]. As in OPA, the keys of an object are not patterns, so their refs stay. */
private fun refHeadVars(t: Term, out: MutableSet<String>) = walk(t) { part ->
    when (part) {
        is Ref -> { (part.head as? Var)?.let { out += it.name }; part.path }
        is ArrayTerm -> part.items
        is SetTerm -> part.items
        is ObjectTerm -> part.entries.map { it.second }
        else -> emptyList()
    }
}

@Rego4kVolatile fun isWildcard(name: String) = name == "_" || name.startsWith("\$_")

/**
 * A var that the compiler made, for example a lifted function parameter (`$arg0`). A wildcard is not generated.
 * As in OPA (`Var.IsGenerated`), a var of the source whose name starts with `__local` is generated too.
 */
@Rego4kVolatile fun isGeneratedVar(name: String) = (name.startsWith("$") && !isWildcard(name)) || displayName(name).startsWith("__local")

/** The name of a var in an error: `_` for a wildcard, and the name without the unique suffix of a nested local (`x$3` is `x`). */
@Rego4kVolatile fun displayName(name: String) = if (isWildcard(name)) "_" else name.substringBefore('$')
