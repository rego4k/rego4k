package rego4k.evaluator

import rego4k.ast.*
import rego4k.ast.terms.*
import rego4k.ast.exprkinds.*
import rego4k.values.*
import rego4k.evaluator.contexts.Ctx
import rego4k.evaluator.contexts.Env
import rego4k.evaluator.trampolines.checkpoint
import rego4k.evaluator.documents.forEachKeyValue
import rego4k.parser.body

// Bodies and expressions: the order of evaluation, `not`, `some ... in`, `every`, blocks, `and` and `or`.

/**
 * Evaluates the expressions of [body] from index [i], in order. Calls [k] one time for each solution of the body.
 * The bindings of an expression are visible to the expressions after it. The compiler ordered the body so that each
 * expression comes after the expressions that bind its vars.
 *
 * A loop evaluates each expression that gives at most one solution, and keeps its bindings in [env] for the
 * expressions after it (see [evalInLoop]). Only an expression that can give more than one solution needs a nested
 * call: its continuation evaluates the expressions after it, one time for each solution. Thus a long body does not
 * use the stack in proportion to its length. At the end, the bindings of the loop are undone.
 *
 * ```rego
 * x := input.n          # one solution: the loop binds x and continues
 * some y in input.ys    # more than one solution: a nested call of evalBody(body, 2) for each y
 * y > x                 # one solution or none: the loop continues, or the body fails
 * ```
 */
internal suspend fun Evaluator.evalBody(body: Body, i: Int, ctx: Ctx, env: Env, k: Continuation): Boolean {
    checkpoint()
    val mark = env.mark()
    try {
        for (j in i until body.size) {
            evalInLoop(body[j], ctx, env) { evalBody(body, j + 1, ctx, env, k) }?.let { return it }
        }
        return k()
    } finally {
        env.undo(mark)
    }
}

/**
 * Evaluates the expression [e] of a body loop ([evalBody] and [evalQuery]). [rest] evaluates the expressions after [e].
 *
 * If [e] gives at most one solution, and its evaluation binds no var, the loop can evaluate it. Then the function
 * returns null if [e] has a solution, and leaves its bindings in [env]: the loop continues. It returns true if [e] has
 * no solution: the body fails, and the search continues before it. These expressions have at most one solution:
 * - `some x`, `not`, `every`, a block, `and` and `or`.
 * - A term that a loop can evaluate ([evaluatesInLoop]) and that gives one value. The value must not be `false`.
 * - `a = b` or `a := b`, where one side gives one value and the other side is a simple pattern ([loopUnification]).
 * - A call with an output argument that is a simple pattern, if the call gives one value.
 *
 * For each other expression, and for a term that gives more than one value, the function calls [rest] for each
 * solution, in a nested call. Then it returns the result of the nested calls.
 *
 * An expression with `with` modifiers runs in the context that the modifiers give (see [contexts]), and [rest] runs
 * in [ctx].
 */
internal suspend fun Evaluator.evalInLoop(e: Expr, ctx: Ctx, env: Env, rest: Continuation): Boolean? {
    val contexts = contexts(e, ctx, env)
    if (contexts.size != 1) return contexts.isEmpty() || evalExpr(e, ctx, env, rest)
    val exprCtx = contexts.single()
    val step = when (val kind = e.kind) {
        is SomeDecl -> return null
        is Not, is Every, is Block, is Logic -> return if (succeeds { kk -> evalExprKind(e, exprCtx, env, kk) }) null else true
        is SomeIn -> return someInLoop(e, kind, exprCtx, env, rest)
        is TermExpr -> loopStep(kind.term, env) ?: return evalTermExpr(kind.term, exprCtx, env, rest)
    }
    val found = ArrayList<Value>(1)
    val collect = ValueContinuation<Value> { found += it; true }
    if (step.arity == null) evalTerm(step.term, exprCtx, env, collect) else evalCall(step.term as Call, step.arity, exprCtx, env, collect)
    return when (found.size) {
        0 -> true
        1 -> if (step.matches(found[0], env)) null else true
        else -> found.all { v -> if (step.pattern == null) v == Bool.FALSE || rest() else unifyValue(step.pattern, v, ctx, env, rest) }
    }
}

/**
 * Evaluates `some k, v in coll` ([s], the kind of [e]) in a body loop. The entries of the collection that match the
 * patterns are the solutions. Each match before the last one needs a nested call of [rest]. The last match leaves its
 * bindings in [env], and the function returns null: the loop continues with them. Thus a series of `some ... in` over
 * collections with one entry does not use the stack. If there is no match, the function returns true: the body fails.
 *
 * If the patterns are not simple, or the evaluation of the collection binds a var or reads rules, every match needs a
 * nested call of [rest]. Then the function returns the result of the nested calls.
 *
 * ```rego
 * some x in [1]         # the loop binds x = 1 and continues
 * some y in [1, 2]      # a nested call of rest with y = 1, then the loop continues with y = 2
 * ```
 */
private suspend fun Evaluator.someInLoop(e: Expr, s: SomeIn, ctx: Ctx, env: Env, rest: Continuation): Boolean? {
    val key = s.key
    val simple = isSimplePattern(s.value) && (key == null || isSimplePattern(key))
    if (!simple || !evaluatesInLoop(s.collection, env)) return evalExprKind(e, ctx, env, rest)
    fun matches(k: Value, v: Value) = (key == null || matchSimple(key, k, env)) && matchSimple(s.value, v, env)
    val found = ArrayList<Pair<Value, Value>>()
    evalTerm(s.collection, ctx, env) { collection ->
        forEachKeyValue(collection) { k, v ->
            val mark = env.mark()
            if (matches(k, v)) found += k to v
            env.undo(mark)
            true
        }
    }
    if (found.isEmpty()) return true
    for ((k, v) in found.dropLast(1)) {
        val mark = env.mark()
        matches(k, v)
        val more = rest()
        env.undo(mark)
        if (!more) return false
    }
    found.last().let { (k, v) -> matches(k, v) }
    return null
}

/**
 * The contexts in which [e] runs: [ctx] with the `with` modifiers of [e] applied, one context for each value of the
 * modifiers (see [applyWiths]). Each `with` value has one value in a compiled body, and its evaluation binds no var.
 * An expression without modifiers runs in [ctx].
 */
internal suspend fun Evaluator.contexts(e: Expr, ctx: Ctx, env: Env): List<Ctx> =
    if (e.with.isEmpty()) listOf(ctx) else withContexts(e, ctx, env)

/** The contexts of [contexts] for an expression [e] with `with` modifiers. */
private suspend fun Evaluator.withContexts(e: Expr, ctx: Ctx, env: Env): List<Ctx> {
    val contexts = ArrayList<Ctx>(1)
    applyWiths(e.with, 0, ctx, ctx, env) { c -> contexts += c; true }
    return contexts
}

/**
 * The evaluation of a term expression in a body loop: the values of [term] must match the simple [pattern]. If [pattern]
 * is null, a value must not be `false`. If [term] is a call with an output argument, [arity] is the arity of its
 * function, and the call gives its result as the value (see [evalCall]).
 */
private class LoopStep(val term: Term, val arity: Int?, val pattern: Term?) {
    fun matches(v: Value, env: Env) = if (pattern == null) v != Bool.FALSE else matchSimple(pattern, v, env)
}

/** The [LoopStep] of the term expression [t], if a body loop can evaluate it (see [evalInLoop]). Else null. See [evalTermExpr]. */
private fun Evaluator.loopStep(t: Term, env: Env): LoopStep? {
    if (t is Call && (t.opName == "eq" || t.opName == "assign")) {
        val (value, pattern) = loopUnification(t.args[0], t.args[1], env) ?: return null
        return LoopStep(value, null, pattern)
    }
    val arity = (t as? Call)?.let { arityOf(it.opName) }
    if (t is Call && arity != null && t.args.size == arity + 1) {
        val output = t.args.last()
        if (!isSimplePattern(output) || !evaluatesInLoop(t, env)) return null
        return LoopStep(t, arity, output)
    }
    if (!evaluatesInLoop(t, env)) return null
    return LoopStep(t, null, null)
}

/** Evaluates one expression. If it has `with` modifiers, the expression runs in a child context. See [applyWiths]. */
internal suspend fun Evaluator.evalExpr(e: Expr, ctx: Ctx, env: Env, k: Continuation): Boolean {
    if (e.with.isNotEmpty()) return applyWiths(e.with, 0, ctx, ctx, env) { c -> evalExprKind(e, c, env, k) }
    return evalExprKind(e, ctx, env, k)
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
    is Not -> if (succeeds { kk -> evalExpr(kind.expr, ctx, env, kk) }) true else k()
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
internal suspend fun Evaluator.evalEvery(every: Every, ctx: Ctx, env: Env, k: Continuation): Boolean {
    return evalTerm(every.domain, ctx, env) { d ->
        val holds = (d is Arr || d is Obj || d is SetV) && forEachKeyValue(d) { key, value ->
            succeeds { kk -> unifyKeyValue(every.key, every.value, key, value, ctx, env) { evalBody(every.body, 0, ctx, env, kk) } }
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
