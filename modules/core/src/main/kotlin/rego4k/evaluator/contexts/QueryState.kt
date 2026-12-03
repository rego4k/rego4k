package rego4k.evaluator.contexts

import rego4k.ast.terms.Term
import rego4k.builtins.contexts.BuiltinContext
import rego4k.optins.Rego4kVolatile

/** The state of one query. The context of the query and all its [Ctx.child] contexts share it. */
@Rego4kVolatile class QueryState(
    /** If true, a builtin error stops the query. If false, a builtin error makes the call undefined. */
    val strict: Boolean,
    /** The context that each builtin gets. It holds the provided values and the memo of one query, for example for `time.now_ns`. */
    val builtinContext: BuiltinContext,
) {
    /**
     * The parts of lazy `with` values that the evaluator evaluates now, in any context. A read of one of them in its own
     * evaluation finds no value. See [rego4k.evaluator.documents.evalLazyRootRef].
     */
    val lazyInProgress = HashSet<Pair<LazyOverride, Term>>()

    /** True after the query called an impure builtin. See [rego4k.evaluator.QueryResult.calledImpureBuiltin]. */
    var calledImpureBuiltin = false
}
