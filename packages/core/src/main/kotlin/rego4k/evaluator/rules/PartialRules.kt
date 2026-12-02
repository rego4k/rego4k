package rego4k.evaluator.rules

import rego4k.ast.RuleKind
import rego4k.ast.terms.Scalar
import rego4k.compiler.compiled.RuleNode
import rego4k.evaluator.Continuation
import rego4k.evaluator.Evaluator
import rego4k.evaluator.contexts.Ctx
import rego4k.evaluator.contexts.Env
import rego4k.evaluator.contexts.RuleEvaluation
import rego4k.evaluator.evalBodyNode
import rego4k.evaluator.tracers.NodeKind
import rego4k.evaluator.evalList
import rego4k.evaluator.evalTerm
import rego4k.evaluator.unifyValue
import rego4k.parser.body
import rego4k.values.Bool
import rego4k.values.Value

// Partial rules: `contains` rules and rules with a suffix (`p[x] := v`), for all keys or for the keys of a ref.

/**
 * The value of the partial rules of [node] at the data path [prefix], for a ref whose keys after the node are [keys].
 * The value is cached in [ctx]. As in OPA (`evalVirtualPartial`), the evaluator first unifies the [keys] with the
 * head ref of each rule (see [collectNodeRules]). Then it evaluates the body of the rules that match and that OPA's rule
 * index keeps (see [candidates]). Thus a ref evaluates
 * only the rules that can give its keys. A null key, or no keys, matches all rules. If the value of all keys is cached
 * already, the evaluator uses it.
 *
 * The value is an object, or a set for `contains` rules with no suffix. Each solution of a rule puts its value
 * at the path of its head ref. Two solutions that put different values at one path are a conflict.
 * OPA does not evaluate the `else` branches and the `default` rules of partial rules, so the evaluator does not either.
 *
 * ```rego
 * package example
 * roles["alice"] := "admin"
 * roles[name] := "dev" if some name in input.devs
 * roles.bob := 1 / 0
 *
 * data.example.roles                # keys []: {"alice": "admin", ...}, with an error for roles.bob
 * data.example.roles.alice          # keys ["alice"]: only the first two rules match, and the value is {"alice": "admin"}
 * ```
 */
internal suspend fun Evaluator.partialValue(node: RuleNode, prefix: List<Value>, keys: List<Value?>, ctx: Ctx): Value {
    val all: RuleEvaluation = node to emptyList()
    if (all in ctx.ruleValues) return ctx.ruleValues[all]!!
    val evaluation = node to keys
    return ctx.ruleValues.getOrCompute(evaluation) {
        evaluateOnce(evaluation, ctx, { "rule ${ruleName(prefix)}" }) { evalPartialRules(node, prefix, keys, ctx) }
    }!!
}

/** Evaluates the partial rules of [node] for the [keys] of a ref, and builds their value. See [partialValue]. */
private suspend fun Evaluator.evalPartialRules(node: RuleNode, prefix: List<Value>, keys: List<Value?>, ctx: Ctx): Value {
    val rules = ruleIndexes.nodeRules(node)
    val builder = PartialDocBuilder(prefix, isSet = rules.all { it.rule.kind == RuleKind.MULTI && it.ref.isEmpty() })
    val candidates = candidates(node, null, ctx).candidates
    if (tracing != null) traceIndex(tracing, node, prefix, candidates)
    for (r in candidates.map { rules[it.group] }) {
        val env = Env()
        unifyKeys(r, keys, 0, ctx, env) {
            evalBodyNode(NodeKind.RULE, r.branch.location, r.branch.body, ctx, env) {
                evalList(r.ref, ctx, env) { path ->
                    if (r.rule.kind == RuleKind.MULTI) evalTerm(r.branch.head.key!!, ctx, env) {
                        builder.add(path, it)
                        tracing?.ruleMember(r.branch.location, prefix + path, it)
                        true
                    } else evalTerm(r.branch.head.value ?: Scalar(Bool.TRUE), ctx, env) {
                        builder.put(path, it)
                        tracing?.ruleValue(r.branch.location, prefix + path, it)
                        true
                    }
                }
            }
        }
    }
    return builder.value()
}

/**
 * Unifies the [keys] of a ref, from index [i], with the head ref of the rule [r], then calls [k]. A null key matches
 * anything. If the ref has a key after the head ref of a `contains` rule, the key must be the member.
 * The bindings are in [env], so the body of the rule sees them.
 *
 * ```rego
 * roles[name] := "dev" if some name in input.devs
 * # keys ["bob"]: name = "bob". Then the body checks that "bob" is in input.devs.
 * roles.alice := "admin"
 * # keys ["bob"]: the key "alice" of the head does not match. k is not called.
 * admins contains u if some u in input.admins
 * # keys ["bob"]: u = "bob". This is the check of `"bob" in data.example.admins`.
 * ```
 */
private suspend fun Evaluator.unifyKeys(r: NodeRule, keys: List<Value?>, i: Int, ctx: Ctx, env: Env, k: Continuation): Boolean {
    if (i == keys.size) return k()
    val term = when {
        i < r.ref.size -> r.ref[i]
        i == r.ref.size && r.rule.kind == RuleKind.MULTI -> r.branch.head.key!!
        else -> return k()
    }
    val key = keys[i] ?: return unifyKeys(r, keys, i + 1, ctx, env, k)
    return unifyValue(term, key, ctx, env) { unifyKeys(r, keys, i + 1, ctx, env, k) }
}
