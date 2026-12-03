package rego4k.ast.traversals

import rego4k.ast.Expr
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.*
import rego4k.trampolines.Trampoline
import rego4k.trampolines.checkpoint
import rego4k.optins.Rego4kVolatile

// Whether a term can be evaluated. The compiler uses this rule to order a body, and the evaluator uses the same rule
// to order the terms of a list. Thus the evaluator can evaluate each expression in the order of the compiler.

/**
 * Returns true if the evaluator can evaluate [t] to values when the vars for which [isBound] is true are bound.
 * - A var in a ref path can be unbound, because the walk of the ref enumerates it. Then the later terms of the path
 *   can use it. An array or object in a ref path is a pattern: its vars can be unbound too.
 * - The items of a composite and the args of a call are evaluated in an order that binds the ref vars first
 *   (see [evaluableAll]).
 * - A nested call is an expression of its own in OPA (`expandExpr`), before the expression that holds it.
 *   Thus the refs around it do not bind its vars. But the refs in another nested call bind its vars, because
 *   OPA can order the expressions of the two calls. The earlier vars of a ref path bind the args of a call in the path.
 * - For a comprehension, [closureReady] tells if it can be evaluated. The refs around it do not bind its vars either.
 *
 * ```rego
 * x               # true only if x is bound
 * input.a[i]      # true: i can be unbound
 * input.a[x[0]]   # true only if x is bound
 * [x, input.a[x]] # true: the ref binds x before the evaluator reads x
 * count(x)        # true only if x is bound
 * [input.a[x], count(x)] # true only if x is bound
 * input.a[x][count(x)]   # true: x is bound before the call
 * count(input.a[x]) < count(x)  # true: the first call binds x for the second call
 * [input.a[x], $"{x}"]   # true only if x is bound: a template string is a call
 * ```
 *
 * A scalar, a var and a ref whose keys are scalars or vars have no nested terms to walk. The function decides them at
 * once, as [Evaluability.term] does. A pattern needs only a walk of its vars (see [varsEvaluable]). Only another term
 * needs the [Trampoline]. Thus the evaluator, which asks for each term that it unifies, pays nothing for the trampoline
 * in the usual case.
 */
@Rego4kVolatile fun evaluable(t: Term, isBound: (String) -> Boolean, closureReady: (Term) -> Boolean): Boolean = when {
    t is Scalar -> true
    t is Var -> evaluableVar(t, isBound)
    t is Ref && t.head is Var && t.path.all { it is Scalar || it is Var } -> evaluableVar(t.head, isBound)
    t.isPattern -> varsEvaluable(t, isBound)
    else -> Trampoline.run { with(Evaluability(closureReady)) { term(t, isBound, isBound) } }
}

/**
 * Returns true if the var [v] can be evaluated: it is the document `input` or `data`, or it is bound. The test of the
 * documents comes first, because the test of a bound var can walk the scopes of a deep nesting.
 */
private fun evaluableVar(v: Var, bound: (String) -> Boolean) = v.name == "input" || v.name == "data" || bound(v.name)

/**
 * Returns true if all [items] can be evaluated in some order. The evaluator first evaluates an item that it can
 * evaluate. The vars in the ref paths of that item are then bound for the other items.
 */
@Rego4kVolatile fun evaluableAll(items: List<Term>, isBound: (String) -> Boolean, closureReady: (Term) -> Boolean): Boolean =
    Trampoline.run { with(Evaluability(closureReady)) { all(items, isBound, isBound) } }

/**
 * Returns true if each var of the pattern [t] can be evaluated (see [isPattern]). A pattern binds no vars, so its items
 * need no order. The walk stops at the first var that cannot be evaluated. Thus the unification of a pattern nested
 * 10000 levels deep, which asks at each level, does not walk the levels below again.
 */
private fun varsEvaluable(t: Term, bound: (String) -> Boolean): Boolean {
    walk(t) { part ->
        when (part) {
            is Var -> if (evaluableVar(part, bound)) emptyList() else return false
            is ArrayTerm -> part.items
            is SetTerm -> part.items
            is ObjectTerm -> part.entries.flatMap { it.toList() }
            else -> emptyList()
        }
    }
    return true
}

/**
 * The rule of [evaluable]. In each function, [bound] tells the vars that are bound for a term, and [calls] tells the
 * vars that are bound for a nested call: the vars of the earlier expressions, and the vars that other nested calls bind.
 * A [Trampoline] runs the functions, and [term] does a checkpoint. Thus a deep term does not overflow the stack.
 */
private class Evaluability(val closureReady: (Term) -> Boolean) {
    /** Returns true if [t] can be evaluated. */
    suspend fun term(t: Term, bound: (String) -> Boolean, calls: (String) -> Boolean): Boolean {
        checkpoint()
        return when (t) {
            is Scalar -> true
            is Var -> evaluableVar(t, bound)
            is Ref -> term(t.head, bound, calls) && path(t.path, bound, calls)
            is ArrayTerm -> if (t.isPattern) varsEvaluable(t, bound) else all(t.items, bound, calls)
            is SetTerm -> if (t.isPattern) varsEvaluable(t, bound) else all(t.items, bound, calls)
            is ObjectTerm -> if (t.isPattern) varsEvaluable(t, bound) else all(t.entries.flatMap { listOf(it.first, it.second) }, bound, calls)
            is Call -> all(t.args, calls, calls)
            is ArrayCompr, is SetCompr, is ObjectCompr -> closureReady(t)
            // OPA makes a template string a call, so it is a nested call too.
            is TemplateString -> t.parts.all {
                when (it) {
                    is Term -> term(it, calls, calls)
                    is Expr -> term((it.kind as TermExpr).term, calls, calls) && it.with.all { w -> term(w.value, calls, calls) }
                    else -> true
                }
            }
        }
    }

    /**
     * Returns true if the [path] of a ref can be evaluated. Its vars can be unbound: the walk of the ref binds them.
     * The function collects the vars of a key only for the keys after it, and adds a test of them only if a key before
     * has vars. Thus refs nested 10000 levels deep in one key each, `a[a[...]]`, take linear time.
     */
    private suspend fun path(path: List<Term>, bound: (String) -> Boolean, calls: (String) -> Boolean): Boolean {
        val pathVars = mutableSetOf<String>()
        return path.withIndex().all { (i, p) ->
            val boundInPath = if (pathVars.isEmpty()) bound else bound.or { it in pathVars }
            when (p) {
                is Var, is ArrayTerm, is ObjectTerm -> { collectVars(p, pathVars, includeClosures = false); true }
                // OPA enumerates a call in a ref path as a var, and then checks the call. Thus the vars of the path bind its args.
                is Call -> all(p.args, boundInPath, boundInPath)
                else -> term(p, boundInPath, calls).also { if (i < path.lastIndex) pathVars += refPathVars(p) }
            }
        }
    }

    /** Returns true if all [items] can be evaluated in some order. */
    suspend fun all(items: List<Term>, bound: (String) -> Boolean, calls: (String) -> Boolean): Boolean {
        val pathVars = mutableSetOf<String>()
        val callVars = mutableSetOf<String>()
        var waiting = items
        while (waiting.isNotEmpty()) {
            val boundItems = if (pathVars.isEmpty() && callVars.isEmpty()) bound else bound.or { name -> name in pathVars || name in callVars }
            val callItems = if (callVars.isEmpty()) calls else calls.or { it in callVars }
            val (ready, rest) = waiting.partition { term(it, boundItems, callItems) }
            if (ready.isEmpty()) return false
            if (rest.isEmpty()) return true
            // Only the items that wait need the vars that the ready items bind. Thus nested collections take linear time.
            val known = pathVars.size + callVars.size
            ready.forEach { pathVars += refPathVars(it); callVars += callRefVars(it) }
            // If the ready items bind no new vars, the items that wait cannot become ready. Thus a nesting with an unbound
            // var and a constant at each level, `[x, [1, [y, ...]]]`, does not examine the levels below again.
            if (pathVars.size + callVars.size == known) return false
            waiting = rest
        }
        return true
    }
}

/** The vars in the ref paths of the nested calls of [t], outside closures. The evaluation of the calls binds them. */
@Rego4kVolatile fun callRefVars(t: Term): Set<String> = mutableSetOf<String>().also { out ->
    walk(t) { part ->
        when (part) {
            is Call -> { out += refPathVars(part); emptyList() }
            is Ref -> listOf(part.head) + part.path
            is ArrayTerm -> part.items
            is SetTerm -> part.items
            is ObjectTerm -> part.entries.flatMap { it.toList() }
            else -> emptyList()
        }
    }
}

/** The vars in the ref paths of [t], outside closures. The evaluation of [t] binds those that are not bound yet. */
@Rego4kVolatile fun refPathVars(t: Term): Set<String> = mutableSetOf<String>().also { out ->
    walk(t) { part ->
        when (part) {
            is Ref -> {
                val (patterns, terms) = part.path.partition { it is Var || it is ArrayTerm || it is ObjectTerm }
                patterns.forEach { collectVars(it, out, includeClosures = false) }
                listOf(part.head) + terms
            }
            is ArrayTerm -> part.items
            is SetTerm -> part.items
            is ObjectTerm -> part.entries.flatMap { it.toList() }
            is Call -> part.args
            else -> emptyList()
        }
    }
}

/**
 * The parts of the array or object [t] that the evaluator evaluates when it unifies the unbound var [v] with [t],
 * if [t] refers to [v] only in object keys. If not, null.
 *
 * OPA's safety check does not examine object keys in a unification. Thus `v = {v: 1}` binds `v` to a cyclic term.
 * OPA evaluates the other parts of the term, and binds `v`. If OPA reads `v` later, it crashes.
 * The evaluator evaluates the parts, and does not bind `v`.
 *
 * ```rego
 * v = {"a": data.d.a, v: 1}     # ["a", data.d.a, 1]: the key `v` is not a part
 * v = [{v: 1}, 2]               # [1, 2]
 * v = {"a": v}                  # null: a value refers to v
 * ```
 */
@Rego4kVolatile fun cyclicParts(v: String, t: Term): List<Term>? {
    if (t !is ArrayTerm && t !is ObjectTerm) return null
    var inKey = false
    val parts = mutableListOf<Term>()
    DeepRecursiveFunction<Term, Unit> { part ->
        when (part) {
            is ArrayTerm -> part.items.forEach { callRecursive(it) }
            is ObjectTerm -> part.entries.forEach { (key, value) ->
                if (v in vars(key)) inKey = true else parts += key
                callRecursive(value)
            }
            else -> parts += part
        }
    }(t)
    return parts.takeIf { inKey && parts.none { v in vars(it) } }
}

private fun vars(t: Term) = mutableSetOf<String>().also { collectVars(t, it, includeClosures = true) }
