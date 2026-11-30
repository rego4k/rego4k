package rego4k.evaluator.documents

import rego4k.ast.*
import rego4k.ast.terms.*
import rego4k.compiler.compiled.CompiledRule
import rego4k.compiler.compiled.RuleNode
import rego4k.errors.RegoException
import rego4k.values.*
import rego4k.evaluator.Evaluator
import rego4k.evaluator.contexts.Ctx
import rego4k.evaluator.contexts.Env
import rego4k.evaluator.evalBody
import rego4k.evaluator.evalList
import rego4k.evaluator.evalTerm
import rego4k.parser.body

// Rule values: complete, partial and default rules, and the `else` chain.

/**
 * The value of the value rules of [node] at the data path [prefix], or null if it is undefined. The value is cached
 * in [ctx]. If the rules need their own value while the evaluator computes it, the evaluator stops with a recursion error.
 *
 * ```rego
 * p := q
 * q := p
 * # ruleValue(p) puts p in ctx.query.inProgress, and evaluates q. ruleValue(q) evaluates p.
 * # p is in ctx.query.inProgress already: "rule data.example.p is recursive".
 * ```
 */
internal fun Evaluator.ruleValue(node: RuleNode, prefix: List<Value>, ctx: Ctx): DocTree? = ctx.ruleValues.getOrCompute(node) {
    if (!ctx.query.inProgress.add(node)) throw RegoException(RegoException.RECURSION, "rule ${ruleName(prefix)} is recursive")
    try {
        val rules = node.rules.filter { it.kind != RuleKind.FUNCTION }
        if (rules.all { it.kind == RuleKind.SINGLE && it.suffix.isEmpty() }) completeRuleValue(rules, prefix, ctx)
        else partialRuleValue(rules, prefix, ctx)
    } finally {
        ctx.query.inProgress.remove(node)
    }
}

/** The name of the rule at the data path [prefix] for error messages, for example `data.example.allow`. */
internal fun Evaluator.ruleName(prefix: List<Value>) = "data." + prefix.joinToString(".") { (it as Str).value }

/**
 * The value of complete rules: single-value rules with no suffix after the path of the node.
 * All the solutions of all the [rules] must give the same value. If not, it is a conflict.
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
private fun Evaluator.completeRuleValue(rules: List<CompiledRule>, prefix: List<Value>, ctx: Ctx): Value? {
    var result: Value? = null
    for (r in rules.filter { !it.isDefault }) {
        evalRuleChain(r, ctx) { _, v ->
            if (result != null && result != v) throw RegoException.conflict(r.rule.location, "rule ${ruleName(prefix)} produced conflicting values")
            result = v
            true
        }
    }
    if (result == null) {
        for (d in rules.filter { it.isDefault }) evalRuleChain(d, ctx) { _, v -> result = v; false }
    }
    return result
}

/**
 * The value of partial rules: `contains` rules, and rules with a suffix after the path of the node (`p[x] := v`).
 * A [PartialDocBuilder] collects all the solutions of all the [rules] into one tree.
 * If there is no solution, the value comes from the first `default` rule that gives one, or else it is empty.
 *
 * ```rego
 * roles["alice"] := "admin"
 * roles[name] := "dev" if some name in input.devs
 * # With input.devs = ["bob"], roles is {"alice": "admin", "bob": "dev"}.
 *
 * admins contains name if roles[name] == "admin"
 * # admins is {"alice"}. If no role is "admin", admins is the empty set.
 * ```
 */
private fun Evaluator.partialRuleValue(rules: List<CompiledRule>, prefix: List<Value>, ctx: Ctx): DocTree {
    val builder = PartialDocBuilder(ruleName(prefix), isSet = rules.any { it.kind == RuleKind.MULTI && it.suffix.isEmpty() })
    for (r in rules.filter { !it.isDefault }) {
        evalRuleChain(r, ctx) { path, v ->
            if (r.kind == RuleKind.MULTI) builder.add(path, v) else builder.put(path, v)
            true
        }
    }
    if (builder.isEmpty()) {
        for (d in rules.filter { it.isDefault }) {
            var dv: Value? = null
            evalRuleChain(d, ctx) { path, v -> if (path.isEmpty()) dv = v else builder.put(path, v); false }
            dv?.let { return it }
        }
    }
    return builder.tree()
}

/**
 * Evaluates the rule [r] with its `else` chain. For each solution, calls [emit] with the suffix of the head and
 * the value. For a `contains` rule, the value is the member. If [emit] returns false, the evaluation stops.
 * The evaluator tries the next `else` branch only if the branch before it has no solution.
 *
 * ```rego
 * grade := "A" if input.score >= 90
 * else := "B" if input.score >= 80
 * else := "C"
 * # With input.score = 85, the first branch has no solution. The second branch has one, so emit([], "B").
 * # The evaluator does not try the third branch.
 *
 * roles[name] := "dev" if some name in input.devs
 * # With input.devs = ["bob", "eve"], emit(["bob"], "dev"), then emit(["eve"], "dev").
 * ```
 */
internal fun Evaluator.evalRuleChain(r: CompiledRule, ctx: Ctx, emit: (suffix: List<Value>, value: Value) -> Boolean) {
    fun emitHead(head: Head, env: Env) = evalList(r.suffix, ctx, env) { suffix ->
        val valueTerm = if (r.kind == RuleKind.MULTI) head.key!! else head.value ?: Scalar(Bool.TRUE)
        evalTerm(valueTerm, ctx, env) { v -> emit(suffix, v) }
    }
    if (r.rule is Rule.Default) { emitHead(r.rule.head, Env()); return }
    for (branch in r.elseChain) {
        var any = false
        val env = Env()
        evalBody(branch.body, 0, ctx, env) { any = true; emitHead(branch.head, env) }
        if (any) return
    }
}
