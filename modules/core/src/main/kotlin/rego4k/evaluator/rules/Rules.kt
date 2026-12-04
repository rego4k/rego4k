package rego4k.evaluator.rules

import rego4k.ast.*
import rego4k.ast.terms.*
import rego4k.compiler.compiled.RuleNode
import rego4k.errors.RegoException
import rego4k.values.*
import rego4k.evaluator.Evaluation
import rego4k.evaluator.ValueContinuation
import rego4k.evaluator.rules.conflicts.Conflicts
import rego4k.evaluator.contexts.Ctx
import rego4k.evaluator.contexts.Env
import rego4k.evaluator.step
import rego4k.evaluator.contexts.RuleEvaluation
import rego4k.evaluator.evalTerm
import rego4k.parser.body
import rego4k.optins.Rego4kVolatile

// Complete rules, the `else` chain, and the recursion check of each evaluation of rules.

/**
 * Evaluates the complete rules of [node] at the data path [prefix], and calls [k] with their value. If the value is
 * undefined, [k] is not called. The value is cached in [ctx]. As in OPA (`evalVirtualComplete`):
 * - OPA's rule index excludes the rules that cannot hold (see [candidates]).
 * - The evaluator calls [k] at the first solution of the rules, and caches its value. Then it evaluates the other
 *   solutions. Each one must give the same value. If not, it is a conflict at the rule or the `else` branch of the
 *   value. Thus an error in [k] comes before a conflict. The message of a conflict lists the values (see [Conflicts]).
 *   The call of [k] is a nested call, so it does a [step] first: a chain of rules can be deep.
 * - If the rules can only give one value (see [headConstant]), the evaluator stops after the first solution.
 * - If there is no solution, the value comes from the `default` rule, if there is one.
 *
 * ```rego
 * p := 1
 * p := 2 if false       # p is 1: the second rule has no solution
 *
 * q := 1
 * q := 2                # conflict: "rule data.example.q produced conflicting values:" and a line for 1 and for 2
 *
 * allow if true
 * allow if 1 / 0 == 1   # allow is true: the evaluator stops after the first rule, so the error does not occur
 *
 * default allow := false
 * allow if input.admin  # allow is false if input.admin is not true
 * ```
 */
@Rego4kVolatile suspend fun Evaluation.evalCompleteRules(node: RuleNode, prefix: List<Value>, ctx: Ctx, k: ValueContinuation<Value>): Boolean {
    val evaluation: RuleEvaluation = node to emptyList()
    rulesRead(node, prefix, ctx)
    if (evaluation in ctx.ruleValues) return ctx.ruleValues[evaluation]?.let { k(it) } ?: true
    return evaluateOnce(evaluation, ctx, { "rule ${ruleName(prefix)}" }) {
        val lookup = candidates(node, null, ctx)
        val rules = lookup.candidates.map { it.branches }
        val stopAtFirst = lookup.earlyExit
        var first: Value? = null
        var more = true
        var conflict: RegoException? = null
        try {
            for (branches in rules) {
                evalRuleChain(branches, stopAtFirst, ctx) { branch, v ->
                    if (first == null) {
                        first = v
                        ctx.ruleValues.put(evaluation, v)
                        ruleValue(branches.first().location, prefix, emptyList(), v)
                        step()
                        more = k(v)
                    } else if (first != v) {
                        throw RegoException.conflict(branch.location, "rule ${ruleName(prefix)} produced conflicting values").also { conflict = it }
                    }
                    !stopAtFirst
                }
                if (stopAtFirst && first != null) break
            }
        } catch (e: RegoException) {
            if (e !== conflict) throw e
            throw conflictingValues(e, rules, stopAtFirst, ctx)
        }
        if (first == null) {
            node.rules.firstOrNull { it.isDefault }?.let { d ->
                val env = Env()
                evalRuleBody(d.rule, emptyList(), stopAtFirst, ctx, env) {
                    evalTerm(d.rule.head.value!!, ctx, env) { v ->
                        first = v
                        ctx.ruleValues.put(evaluation, v)
                        ruleValue(d.rule.location, prefix, emptyList(), v)
                        more = k(v)
                        false
                    }
                }
            }
        }
        if (first == null) ctx.ruleValues.put(evaluation, null)
        more
    }
}

/** The value of the complete rules of [node] at the data path [prefix], or null if it is undefined. See [evalCompleteRules]. */
@Rego4kVolatile suspend fun Evaluation.completeValue(node: RuleNode, prefix: List<Value>, ctx: Ctx): Value? {
    var value: Value? = null
    evalCompleteRules(node, prefix, ctx) { value = it; true }
    return value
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
@Rego4kVolatile inline fun <V> evaluateOnce(evaluation: RuleEvaluation, ctx: Ctx, name: () -> String, compute: () -> V): V {
    if (!ctx.inProgress.add(evaluation)) throw RegoException(RegoException.RECURSION, "${name()} is recursive")
    try {
        return compute()
    } finally {
        ctx.inProgress.remove(evaluation)
    }
}

/** The name of the rule at the data path [prefix] for error messages, for example `data.example.allow`. */
@Rego4kVolatile fun ruleName(prefix: List<Value>) = "data." + prefix.joinToString(".") { (it as Str).value }

/**
 * Evaluates the [branches] of a complete rule: the rule and its `else` branches. For each solution, calls [emit] with the value.
 * If the evaluation stops after the first solution of the rules, [early] is true.
 * If [emit] returns false, the evaluation stops.
 * The evaluator tries the next `else` branch only if the branch before it has no solution. A solution whose value is
 * undefined is not a solution: OPA moves the value into the body (`rewriteRefsInHead`).
 *
 * ```rego
 * grade := "A" if input.score >= 90
 * else := "B" if input.score >= 80
 * else := "C"
 * # With input.score = 85, the first branch has no solution. The second branch has one, so emit("B").
 * # The evaluator does not try the third branch.
 * ```
 */
private suspend fun Evaluation.evalRuleChain(branches: List<Rule.Defined>, early: Boolean, ctx: Ctx, emit: suspend (Rule.Defined, Value) -> Boolean) {
    for (branch in branches) {
        var any = false
        val env = Env()
        evalRuleBody(branch, branch.body, early, ctx, env) { evalTerm(branch.head.value ?: Scalar(Bool.TRUE), ctx, env) { v -> any = true; emit(branch, v) } }
        if (any) return
    }
}

/**
 * The [conflict] of the complete [rules], with a line for each value that conflicts (see [Conflicts]). As OPA does,
 * the evaluator evaluates the [rules] again, and stops the evaluation of a rule at its first value that conflicts. If
 * an error occurs, the message has the values before the error.
 *
 * ```rego
 * allow := 1
 * allow := x if some x in [2, 3]
 * # "rule data.example.allow produced conflicting values:\n  1 at policy.rego:1\n  2 at policy.rego:2"
 * ```
 */
private suspend fun Evaluation.conflictingValues(conflict: RegoException, rules: List<List<Rule.Defined>>, early: Boolean, ctx: Ctx): RegoException {
    val conflicts = Conflicts()
    try {
        for (branches in rules) {
            evalRuleChain(branches, early, ctx) { branch, v -> conflicts.add(branch.location, v) }
            if (conflicts.full) break
        }
    } catch (_: RegoException) {
        // The message has the values before the error.
    }
    return conflicts.error(conflict)
}
