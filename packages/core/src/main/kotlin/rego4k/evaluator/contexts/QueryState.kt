package rego4k.evaluator.contexts

import rego4k.builtins.BuiltinContext
import rego4k.compiler.compiled.RuleNode

/** The state of one query. The context of the query and all its [Ctx.child] contexts share it. */
internal class QueryState(
    /** If true, a builtin error stops the query. If false, a builtin error makes the call undefined. */
    val strict: Boolean,
    /** The context that each builtin gets. It holds the clock and the memo of one query, for example for `time.now_ns`. */
    val builtinContext: BuiltinContext,
) {
    /**
     * The rule nodes and the function nodes that the evaluator computes now, in all contexts of the query.
     * If a rule or a function needs itself, also in a `with` context, the node is in this set already.
     * Then the evaluator stops with a recursion error. See [rego4k.evaluator.documents.ruleValue] and [rego4k.evaluator.callUserFunction].
     */
    val inProgress = HashSet<RuleNode>()
}
