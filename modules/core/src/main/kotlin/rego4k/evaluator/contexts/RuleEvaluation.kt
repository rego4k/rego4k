package rego4k.evaluator.contexts

import rego4k.compiler.compiled.RuleNode
import rego4k.values.Value
import rego4k.optins.Rego4kVolatile

/**
 * One evaluation of the rules of a node: the node, and keys. The [Ctx] caches the value of each evaluation, and
 * [Ctx.inProgress] holds the evaluations that run now. The keys tell which part of the value the evaluation computes:
 * - The whole value of the rules: no keys.
 * - Partial rules, for a ref that selects some keys: the keys of the ref after the node. A null key is a key that the
 *   ref does not fix, for example a var that is not bound. See [rego4k.evaluator.rules.partialValue].
 * - A function: the values of its args.
 *
 * ```rego
 * data.example.allow          # (allow, [])
 * data.example.roles["bob"]   # (roles, ["bob"]), if roles is a partial rule
 * data.example.f(1, 2)        # (f, [1, 2])
 * ```
 */
@Rego4kVolatile typealias RuleEvaluation = Pair<RuleNode, List<Value?>>
