package rego4k.evaluator

import rego4k.ast.*
import rego4k.ast.terms.*
import rego4k.ast.exprkinds.*
import rego4k.values.*
import rego4k.evaluator.contexts.Ctx
import rego4k.evaluator.contexts.Env
import rego4k.evaluator.documents.forEachKeyValue
import rego4k.parser.body

// Bodies and expressions: the order of evaluation, `not`, `some ... in`, `every`, blocks, `and` and `or`.

/**
 * Evaluates the expressions of [body] from index [i], in order. Calls [k] one time for each solution of the body.
 * The continuation of expression `i` evaluates expression `i + 1`. Thus the bindings of an expression are visible
 * to the expressions after it. The compiler ordered the body so that each expression comes after the expressions
 * that bind its vars.
 *
 * ```rego
 * x := input.n
 * y := x + 1
 * # evalExpr(`x := input.n`) binds x, then calls evalBody(body, 1). That evaluates `y := x + 1` with x bound.
 * # After the last expression, evalBody(body, 2) calls k with x and y bound.
 * ```
 */
internal fun Evaluator.evalBody(body: Body, i: Int, ctx: Ctx, env: Env, k: Continuation): Boolean {
    if (i == body.size) return k()
    return evalExpr(body[i], ctx, env) { evalBody(body, i + 1, ctx, env, k) }
}

/** Evaluates one expression. If it has `with` modifiers, the expression runs in a child context. See [applyWiths]. */
internal fun Evaluator.evalExpr(e: Expr, ctx: Ctx, env: Env, k: Continuation): Boolean {
    if (e.with.isNotEmpty()) return applyWiths(e.with, 0, ctx, ctx, env) { c -> evalExprAfterWiths(e, c, env, k) }
    return evalExprAfterWiths(e, ctx, env, k)
}

/**
 * Evaluates [e] in [ctx], which has the `with` modifiers of [e] applied already.
 * A negated expression (`not`) succeeds one time, with no bindings, if the expression has no solution.
 *
 * ```rego
 * not input.admin
 * # The evaluator looks for one solution of `input.admin`. It stops at the first solution.
 * # If there is no solution, it calls k one time. If there is a solution, it does not call k.
 * ```
 */
internal fun Evaluator.evalExprAfterWiths(e: Expr, ctx: Ctx, env: Env, k: Continuation): Boolean {
    if (e.negated) return if (succeeds { kk -> evalExprKind(e, ctx, env, kk) }) true else k()
    return evalExprKind(e, ctx, env, k)
}

/**
 * Evaluates the [ExprKind] of [e]:
 * - `some x`: it declares a var and does not bind it. It always succeeds.
 * - `some k, v in coll`: it unifies `k` and `v` with each key and value of `coll`, and calls [k] for each match.
 * - `every`, a block, `and` and `or` succeed a maximum of one time. Their bindings stay inside them.
 * - A term: see [evalTermExpr].
 *
 * ```rego
 * some i, "admin" in ["dev", "admin"]
 * # The value pattern "admin" matches only index 1. Thus k is called one time, with i = 1.
 *
 * input.admin or input.owner
 * # If input.admin is true, the evaluator does not evaluate input.owner. Then it calls k one time.
 * ```
 */
internal fun Evaluator.evalExprKind(e: Expr, ctx: Ctx, env: Env, k: Continuation): Boolean = when (val kind = e.kind) {
    is SomeDecl -> k()
    is SomeIn -> evalTerm(kind.collection, ctx, env) { collection ->
        forEachKeyValue(collection) { key, value -> unifyKeyValue(kind.key, kind.value, key, value, ctx, env, k) }
    }
    is Every -> evalEvery(kind, ctx, env, k)
    is Block -> if (succeeds { kk -> evalBody(kind.body, 0, ctx, env, kk) }) k() else true
    is Logic -> {
        val left = succeeds { kk -> evalExpr(kind.left, ctx, env, kk) }
        val holds = when (kind) {
            is Logic.And -> left && succeeds { kk -> evalExpr(kind.right, ctx, env, kk) }
            is Logic.Or -> left || succeeds { kk -> evalExpr(kind.right, ctx, env, kk) }
        }
        if (holds) k() else true
    }
    is TermExpr -> evalTermExpr(kind.term, ctx, env, k)
}

/**
 * Unifies the [keyTerm] (if there is one) with [key], and the [valueTerm] with [value]. Then calls [k].
 * `some` and `every` use it for the entries of the collection.
 */
private fun Evaluator.unifyKeyValue(keyTerm: Term?, valueTerm: Term, key: Value, value: Value, ctx: Ctx, env: Env, k: Continuation): Boolean =
    if (keyTerm != null) unifyValue(keyTerm, key, ctx, env) { unifyValue(valueTerm, value, ctx, env, k) }
    else unifyValue(valueTerm, value, ctx, env, k)

/**
 * Returns true if [f] reaches its continuation at least one time. It stops at the first success,
 * and it undoes the bindings of that success.
 *
 * ```
 * succeeds { kk -> evalBody(body, 0, ctx, env, kk) }   // Has the body a solution?
 * ```
 */
internal inline fun Evaluator.succeeds(f: (Continuation) -> Boolean): Boolean {
    var found = false
    f { found = true; false }
    return found
}

/**
 * Evaluates `every`. It succeeds one time if the body has a solution for each entry of the domain.
 * If the domain is undefined or is not a collection, `every` fails. If the domain has more than one value,
 * the evaluator uses only the first value.
 *
 * ```rego
 * every x in [1, 2, 3] { x > 1 }
 * # x = 1: the body `x > 1` has no solution. The evaluator stops, and does not try x = 2 or x = 3.
 * # Thus `every` fails, and k is not called.
 *
 * every x in [] { false }
 * # The domain has no entries, so `every` succeeds.
 * ```
 */
internal fun Evaluator.evalEvery(every: Every, ctx: Ctx, env: Env, k: Continuation): Boolean {
    var domain: Value? = null
    evalTerm(every.domain, ctx, env) { domain = it; false }
    val d = domain
    val holds = (d is Arr || d is Obj || d is SetV) && forEachKeyValue(d) { key, value ->
        succeeds { kk -> unifyKeyValue(every.key, every.value, key, value, ctx, env) { evalBody(every.body, 0, ctx, env, kk) } }
    }
    return if (holds) k() else true
}

/**
 * Evaluates an expression that is one term:
 * - `a = b` and `a := b` unify the two sides. See [unify].
 * - A call with one more arg than the arity of the function gives the result to that arg. See [evalCall].
 * - Any other term succeeds for each value that is not `false`.
 *
 * ```rego
 * [x, 2] = [1, y]         # x = 1, y = 2
 * count([1, 2], n)        # n = 2: the same as `n := count([1, 2])`
 * input.users[_].name     # It succeeds one time for each user with a name.
 * 0                       # It succeeds: only `false` fails, and an undefined term gives no solution.
 * ```
 */
internal fun Evaluator.evalTermExpr(t: Term, ctx: Ctx, env: Env, k: Continuation): Boolean {
    if (t is Call) {
        when (t.opName) {
            "eq" -> return unify(t.args[0], t.args[1], ctx, env, k)
            "assign" -> return unify(t.args[0], t.args[1], ctx, env, k)
        }
        val arity = arityOf(t.opName)
        if (arity != null && t.args.size == arity + 1) {
            return evalCall(t, arity, ctx, env) { v -> unifyValue(t.args.last(), v, ctx, env, k) }
        }
    }
    return evalTerm(t, ctx, env) { v -> if (v == Bool.FALSE) true else k() }
}
