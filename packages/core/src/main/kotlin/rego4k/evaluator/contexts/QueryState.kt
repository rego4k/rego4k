package rego4k.evaluator.contexts

import rego4k.builtins.BuiltinContext
import java.util.Collections
import java.util.IdentityHashMap

/** The state of one query. The context of the query and all its [Ctx.child] contexts share it. */
internal class QueryState(
    /** If true, a builtin error stops the query. If false, a builtin error makes the call undefined. */
    val strict: Boolean,
    /** The context that each builtin gets. It holds the clock and the memo of one query, for example for `time.now_ns`. */
    val builtinContext: BuiltinContext,
) {
    /**
     * The lazy `with` overrides that the evaluator evaluates now, in any context. A read of one of them in its own
     * value finds no value. See [rego4k.evaluator.documents.readLazy].
     */
    val lazyInProgress: MutableSet<LazyOverride> = Collections.newSetFromMap(IdentityHashMap())
}
