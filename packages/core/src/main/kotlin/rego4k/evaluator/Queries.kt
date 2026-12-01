package rego4k.evaluator

import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.*
import rego4k.evaluator.contexts.Ctx
import rego4k.evaluator.contexts.Env
import rego4k.evaluator.trampolines.checkpoint
import rego4k.values.Bool
import rego4k.values.Value

// A query: the expressions whose value OPA's `rego` package captures (`rewriteQueryToCaptureValue`).

/**
 * Evaluates the expressions of the query [body] from index [i], as OPA's `rego` package does. OPA captures the value of
 * each expression that is a term, or a call without an output argument (see [capturesValue]). Such an expression does
 * not fail for the value `false`: OPA checks the captured values after the last expression, and a solution with a
 * captured `false` gives no result. [falses] counts the captured `false` values of the expressions before [i].
 *
 * OPA's `rego` package gives a result for a query of one such expression, also if its value is `false`. The evaluator
 * does not, as the conformance suite of OPA (`topdown`) does not.
 *
 * ```rego
 * false; x := 1 / 0     # The error of 1 / 0 occurs: the check of false comes after the last expression.
 * false; x := 1         # No result.
 * input.nope; x := 1/0  # No result and no error: an undefined expression stops the query at once.
 * ```
 *
 * As in [evalBody], a loop evaluates each expression that gives at most one solution, and a nested call evaluates the
 * expressions after an expression that can give more than one solution. Thus a long query does not use the stack in
 * proportion to its length.
 */
internal suspend fun Evaluator.evalQuery(body: Body, i: Int, falses: Int, ctx: Ctx, env: Env, k: Continuation): Boolean {
    checkpoint()
    val mark = env.mark()
    try {
        var captured = falses
        for (j in i until body.size) {
            val e = body[j]
            val before = captured
            val next = ValueContinuation<Value?> { v -> evalQuery(body, j + 1, if (v == Bool.FALSE) before + 1 else before, ctx, env, k) }
            if (!capturesValue(e)) {
                evalInLoop(e, ctx, env) { next(null) }?.let { return it }
                continue
            }
            val term = (e.kind as TermExpr).term
            val all = Continuation { applyWiths(e.with, 0, ctx, ctx, env) { c -> evalTerm(term, c, env, next) } }
            if (!evaluatesInLoop(term, env)) return all()
            val contexts = contexts(e, ctx, env)
            if (contexts.size != 1) return contexts.isEmpty() || all()
            val found = ArrayList<Value>(1)
            evalTerm(term, contexts.single(), env) { found += it; true }
            when (found.size) {
                0 -> return true
                1 -> if (found[0] == Bool.FALSE) captured++
                else -> return found.all { next(it) }
            }
        }
        return if (captured > 0) true else k()
    } finally {
        env.undo(mark)
    }
}

/**
 * Returns true if OPA captures the value of [e]: a term, or a call of a function that has a result, without an output
 * argument. `=`, `:=` and `print` have no value to capture.
 */
private fun Evaluator.capturesValue(e: Expr): Boolean {
    val t = (e.kind as? TermExpr)?.term ?: return false
    return t !is Call || (t.opName !in setOf("eq", "assign") && arityOf(t.opName) == t.args.size)
}
