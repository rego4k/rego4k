package rego4k.ast.traversals

import rego4k.ast.Expr
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.*

// Whether a term can be evaluated. The compiler uses this rule to order a body, and the evaluator uses the same rule
// to order the terms of a list. Thus the evaluator can evaluate each expression in the order of the compiler.

/**
 * Returns true if the evaluator can evaluate [t] to values when the vars for which [isBound] is true are bound.
 * - A var in a ref path can be unbound, because the walk of the ref enumerates it. Then the later terms of the path
 *   can use it. An array or object in a ref path is a pattern: its vars can be unbound too.
 * - The items of a composite and the args of a call are evaluated in an order that binds the ref vars first
 *   (see [evaluableAll]).
 * - For a comprehension, [closureReady] tells if it can be evaluated. Its vars are not bound by the refs around it.
 *
 * ```rego
 * x               # true only if x is bound
 * input.a[i]      # true: i can be unbound
 * input.a[x[0]]   # true only if x is bound
 * [x, input.a[x]] # true: the ref binds x before the evaluator reads x
 * count(x)        # true only if x is bound
 * ```
 */
internal fun evaluable(t: Term, isBound: (String) -> Boolean, closureReady: (Term) -> Boolean): Boolean = when (t) {
    is Scalar -> true
    is Var -> isBound(t.name) || t.name == "input" || t.name == "data"
    is Ref -> evaluable(t.head, isBound, closureReady) && run {
        val pathVars = mutableSetOf<String>()
        val boundInPath = { name: String -> name in pathVars || isBound(name) }
        t.path.all { p ->
            when (p) {
                is Var, is ArrayTerm, is ObjectTerm -> { collectVars(p, pathVars, includeClosures = false); true }
                else -> evaluable(p, boundInPath, closureReady).also { pathVars += refPathVars(p) }
            }
        }
    }
    is ArrayTerm -> evaluableAll(t.items, isBound, closureReady)
    is SetTerm -> evaluableAll(t.items, isBound, closureReady)
    is ObjectTerm -> evaluableAll(t.entries.flatMap { listOf(it.first, it.second) }, isBound, closureReady)
    is Call -> evaluableAll(t.args, isBound, closureReady)
    is ArrayCompr, is SetCompr, is ObjectCompr -> closureReady(t)
    is TemplateString -> t.parts.all {
        when (it) {
            is Term -> evaluable(it, isBound, closureReady)
            is Expr -> evaluable((it.kind as TermExpr).term, isBound, closureReady) && it.with.all { w -> evaluable(w.value, isBound, closureReady) }
            else -> true
        }
    }
}

/**
 * Returns true if all [items] can be evaluated in some order. The evaluator first evaluates an item that it can
 * evaluate. The vars in the ref paths of that item are then bound for the other items.
 */
internal fun evaluableAll(items: List<Term>, isBound: (String) -> Boolean, closureReady: (Term) -> Boolean): Boolean {
    val bound = mutableSetOf<String>()
    var waiting = items
    while (waiting.isNotEmpty()) {
        val (ready, rest) = waiting.partition { evaluable(it, { name -> name in bound || isBound(name) }, closureReady) }
        if (ready.isEmpty()) return false
        ready.forEach { bound += refPathVars(it) }
        waiting = rest
    }
    return true
}

/** The vars in the ref paths of [t], outside closures. The evaluation of [t] binds those that are not bound yet. */
internal fun refPathVars(t: Term): Set<String> = when (t) {
    is Ref -> refPathVars(t.head) + t.path.flatMap { p ->
        when (p) {
            is Var, is ArrayTerm, is ObjectTerm -> mutableSetOf<String>().also { collectVars(p, it, includeClosures = false) }
            else -> refPathVars(p)
        }
    }
    is ArrayTerm -> t.items.flatMap { refPathVars(it) }.toSet()
    is SetTerm -> t.items.flatMap { refPathVars(it) }.toSet()
    is ObjectTerm -> t.entries.flatMap { refPathVars(it.first) + refPathVars(it.second) }.toSet()
    is Call -> t.args.flatMap { refPathVars(it) }.toSet()
    else -> emptySet()
}
