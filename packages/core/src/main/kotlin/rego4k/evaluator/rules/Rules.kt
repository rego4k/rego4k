package rego4k.evaluator.rules

import rego4k.ast.*
import rego4k.ast.terms.*
import rego4k.compiler.compiled.CompiledRule
import rego4k.compiler.compiled.RuleNode
import rego4k.errors.RegoException
import rego4k.values.*
import rego4k.evaluator.Evaluator
import rego4k.evaluator.contexts.Ctx
import rego4k.evaluator.contexts.Env
import rego4k.evaluator.contexts.RuleEvaluation
import rego4k.evaluator.evalBody
import rego4k.evaluator.evalTerm
import rego4k.parser.body

// Complete rules, the `else` chain, and the recursion check of each evaluation of rules.

/**
 * The value of the complete rules of [node] at the data path [prefix], or null if it is undefined. The value is cached
 * in [ctx]. All the solutions of all the rules must give the same value. If not, it is a conflict.
 * If there is no solution, the value comes from the `default` rule, if there is one.
 *
 * ```rego
 * p := 1
 * p := 2 if false       # p is 1: the second rule has no solution
 *
 * q := 1
 * q := 2                # conflict: "rule data.example.q produced conflicting values"
 *
 * default allow := false
 * allow if input.admin  # allow is false if input.admin is not true
 * ```
 */
internal fun Evaluator.completeValue(node: RuleNode, prefix: List<Value>, ctx: Ctx): Value? {
    val evaluation: RuleEvaluation = node to emptyList()
    return ctx.ruleValues.getOrCompute(evaluation) {
        evaluateOnce(evaluation, ctx, { "rule ${ruleName(prefix)}" }) {
            var result: Value? = null
            for (r in node.rules.filter { it.kind != RuleKind.FUNCTION && !it.isDefault }) {
                evalRuleChain(r, ctx) { v ->
                    if (result != null && result != v) throw RegoException.conflict(r.rule.location, "rule ${ruleName(prefix)} produced conflicting values")
                    result = v
                    true
                }
            }
            if (result == null) {
                for (d in node.rules.filter { it.isDefault }) evalRuleChain(d, ctx) { v -> result = v; false }
            }
            result
        }
    }
}

/**
 * Runs [compute], the [evaluation] of rules or of a function, and returns its result. If the evaluation needs itself,
 * the evaluator stops with a recursion error. The [name] of the rule or function is for the message.
 *
 * ```rego
 * p := q
 * q := p
 * # The evaluation of p evaluates q, and the evaluation of q evaluates p again: "rule data.example.p is recursive".
 * ```
 */
internal inline fun <V> evaluateOnce(evaluation: RuleEvaluation, ctx: Ctx, name: () -> String, compute: () -> V): V {
    if (!ctx.query.inProgress.add(evaluation)) throw RegoException(RegoException.RECURSION, "${name()} is recursive")
    try {
        return compute()
    } finally {
        ctx.query.inProgress.remove(evaluation)
    }
}

/** The name of the rule at the data path [prefix] for error messages, for example `data.example.allow`. */
internal fun ruleName(prefix: List<Value>) = "data." + prefix.joinToString(".") { (it as Str).value }

/**
 * Evaluates the complete rule [r] with its `else` chain. For each solution, calls [emit] with the value.
 * If [emit] returns false, the evaluation stops.
 * The evaluator tries the next `else` branch only if the branch before it has no solution.
 *
 * ```rego
 * grade := "A" if input.score >= 90
 * else := "B" if input.score >= 80
 * else := "C"
 * # With input.score = 85, the first branch has no solution. The second branch has one, so emit("B").
 * # The evaluator does not try the third branch.
 * ```
 */
private fun Evaluator.evalRuleChain(r: CompiledRule, ctx: Ctx, emit: (value: Value) -> Boolean) {
    fun emitHead(head: Head, env: Env) = evalTerm(head.value ?: Scalar(Bool.TRUE), ctx, env, emit)
    if (r.rule is Rule.Default) { emitHead(r.rule.head, Env()); return }
    for (branch in r.elseChain) {
        var any = false
        val env = Env()
        evalBody(branch.body, 0, ctx, env) { any = true; emitHead(branch.head, env) }
        if (any) return
    }
}
