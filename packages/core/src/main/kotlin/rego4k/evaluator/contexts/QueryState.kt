package rego4k.evaluator.contexts

import rego4k.builtins.BuiltinContext

/** The state of one query. The context of the query and all its [Ctx.child] contexts share it. */
internal class QueryState(
    /** If true, a builtin error stops the query. If false, a builtin error makes the call undefined. */
    val strict: Boolean,
    /** The context that each builtin gets. It holds the clock and the memo of one query, for example for `time.now_ns`. */
    val builtinContext: BuiltinContext,
)
