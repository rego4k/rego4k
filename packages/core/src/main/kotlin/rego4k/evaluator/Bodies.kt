package rego4k.evaluator

import rego4k.ast.*
import rego4k.ast.terms.*
import rego4k.ast.exprkinds.*
import rego4k.values.*
import rego4k.evaluator.contexts.Ctx
import rego4k.evaluator.contexts.Env
import rego4k.trampolines.checkpoint
import rego4k.evaluator.documents.forEachKeyValue
import rego4k.ast.sources.Location
import rego4k.evaluator.tracers.NodeKind
import rego4k.evaluator.tracers.Tracing
import rego4k.evaluator.tracers.withText
import rego4k.parser.body

// Bodies and expressions: the order of evaluation, `not`, `some ... in`, `every`, blocks, `and` and `or`.

/**
 * Evaluates the expressions of [body] from index [i], in order. Calls [k] one time for each solution of the body.
 * The bindings of an expression are visible to the expressions after it. The compiler ordered the body so that each
 * expression comes after the expressions that bind its vars.
 *
 * ```rego
 * x := input.n          # evalBody(body, 0): bind x, and call evalBody(body, 1) as the continuation
 * some y in input.ys    # evalBody(body, 1): for each y, bind y, and call evalBody(body, 2)
 * y > x                 # evalBody(body, 2): if y > x, call evalBody(body, 3), which calls k
 * ```
 */
internal suspend fun Evaluator.evalBody(body: Body, i: Int, ctx: Ctx, env: Env, k: Continuation): Boolean {
    checkpoint()
    if (i == body.size) return k()
    return evalExpr(body[i], ctx, env) { evalBody(body, i + 1, ctx, env, k) }
}

/** Evaluates one expression. If it has `with` modifiers, the expression runs in a child context. See [applyWiths]. */
internal suspend fun Evaluator.evalExpr(e: Expr, ctx: Ctx, env: Env, k: Continuation): Boolean {
    if (tracing != null) return traceExpr(tracing, e, ctx, env, k)
    if (e.with.isNotEmpty()) return applyWiths(e.with, 0, ctx, ctx, env) { c -> evalExprKind(e, c, env, k) }
    return evalExprKind(e, ctx, env, k)
}

/**
 * [evalExpr] with a tracer: the expression is a node of the trace, of the kind [NodeKind.NOT] for a `not` expression
 * and [NodeKind.EXPR] for other expressions. If it has `with` modifiers, the evaluation in the context of the
 * modifiers is a [NodeKind.WITH] node in it.
 */
private suspend fun Evaluator.traceExpr(tracing: Tracing, e: Expr, ctx: Ctx, env: Env, k: Continuation): Boolean =
    traceLocation(e).let { location ->
        tracing.node(if (e.kind is Not) NodeKind.NOT else NodeKind.EXPR, location, env, k) { exit ->
            if (e.with.isEmpty()) evalExprKind(e, ctx, env, exit)
            else applyWiths(e.with, 0, ctx, ctx, env) { c -> tracing.node(NodeKind.WITH, location, env, exit) { kk -> evalExprKind(e, c, env, kk) } }
        }
    }

/** The location of [e] for the trace. If the compiler made the expression, the text is the text of its term (see [withText]). */
private fun traceLocation(e: Expr): Location? = (e.kind as? TermExpr)?.let { e.location.withText(it.term) } ?: e.location

/**
 * Evaluates a nested [body]: the body of a query, a rule, a function, a comprehension or `every`. With a tracer, the
 * body is a [node] of the trace at [location].
 */
internal suspend fun Evaluator.evalBodyNode(node: NodeKind, location: Location?, body: Body, ctx: Ctx, env: Env, k: Continuation): Boolean {
    if (tracing == null) return evalBody(body, 0, ctx, env, k)
    return tracing.node(node, location, env, k) { exit -> evalBody(body, 0, ctx, env, exit) }
}

/**
 * Evaluates the [ExprKind] of [e] in [ctx], which has the `with` modifiers of [e] applied already:
 * - `some x`: it declares a var and does not bind it. It always succeeds.
 * - `some k, v in coll`: it unifies `k` and `v` with each key and value of `coll`, and calls [k] for each match.
 * - `not`, `every`, a block, `and` and `or` succeed a maximum of one time. Their bindings stay inside them.
 * - A term: see [evalTermExpr].
 *
 * ```rego
 * some i, "admin" in ["dev", "admin"]
 * # The value pattern "admin" matches only index 1. Thus k is called one time, with i = 1.
 *
 * not input.admin
 * # The evaluator looks for one solution of `input.admin`. It stops at the first solution.
 * # If there is no solution, it calls k one time. If there is a solution, it does not call k.
 *
 * input.admin or input.owner
 * # If input.admin is true, the evaluator does not evaluate input.owner. Then it calls k one time.
 * ```
 */
internal suspend fun Evaluator.evalExprKind(e: Expr, ctx: Ctx, env: Env, k: Continuation): Boolean = when (val kind = e.kind) {
    is SomeDecl -> k()
    is SomeIn -> evalTerm(kind.collection, ctx, env) { collection ->
        forEachKeyValue(collection) { key, value -> unifyKeyValue(kind.key, kind.value, key, value, ctx, env, k) }
    }
    is Every -> evalEvery(kind, e.location, ctx, env, k)
    is Not, is Block, is Logic -> evalCheck(kind, ctx, env, k)
    is TermExpr -> evalTermExpr(kind.term, ctx, env, k)
}

/**
 * Evaluates `not`, a block, `and` or `or` ([kind]): each of them looks for one solution of its parts, and keeps no
 * bindings. If the check holds, calls [k] one time.
 */
private suspend fun Evaluator.evalCheck(kind: ExprKind, ctx: Ctx, env: Env, k: Continuation): Boolean {
    checkpoint()
    val holds = when (kind) {
        is Not -> !succeeds { kk -> evalExpr(kind.expr, ctx, env, kk) }
        is Block -> succeeds { kk -> evalBody(kind.body, 0, ctx, env, kk) }
        is Logic.And -> succeeds { kk -> evalExpr(kind.left, ctx, env, kk) } && succeeds { kk -> evalExpr(kind.right, ctx, env, kk) }
        is Logic.Or -> succeeds { kk -> evalExpr(kind.left, ctx, env, kk) } || succeeds { kk -> evalExpr(kind.right, ctx, env, kk) }
        is SomeDecl, is SomeIn, is Every, is TermExpr -> error("not a check: $kind")
    }
    return if (holds) k() else true
}

/**
 * Unifies the [keyTerm] (if there is one) with [key], and the [valueTerm] with [value]. Then calls [k].
 * `some` and `every` use it for the entries of the collection.
 */
private suspend fun Evaluator.unifyKeyValue(keyTerm: Term?, valueTerm: Term, key: Value, value: Value, ctx: Ctx, env: Env, k: Continuation): Boolean =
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
 * If the domain is not a collection, `every` fails. The compiler binds the domain to a var in an expression before
 * `every`, as OPA does. Thus the domain has one value.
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
internal suspend fun Evaluator.evalEvery(every: Every, location: Location?, ctx: Ctx, env: Env, k: Continuation): Boolean {
    return evalTerm(every.domain, ctx, env) { d ->
        val holds = (d is Arr || d is Obj || d is SetV) && forEachKeyValue(d) { key, value ->
            succeeds { kk -> unifyKeyValue(every.key, every.value, key, value, ctx, env) { evalBodyNode(NodeKind.EVERY, location, every.body, ctx, env, kk) } }
        }
        if (holds) k() else true
    }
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
internal suspend fun Evaluator.evalTermExpr(t: Term, ctx: Ctx, env: Env, k: Continuation): Boolean {
    if (t is Call) {
        when (t.opName) {
            "eq", "assign" -> return unify(t.args[0], t.args[1], ctx, env, if (tracing == null) k else tracing.unifies(t.location.withText(t), env, k))
        }
        val arity = arityOf(t.opName)
        if (arity != null && t.args.size == arity + 1) {
            return evalCall(t, arity, ctx, env) { v -> unifyValue(t.args.last(), v, ctx, env, k) }
        }
    }
    return evalTerm(t, ctx, env) { v -> if (v == Bool.FALSE) true else k() }
}
