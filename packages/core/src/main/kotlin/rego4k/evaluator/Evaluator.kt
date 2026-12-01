package rego4k.evaluator

import rego4k.builtins.BuiltinContext
import rego4k.builtins.Builtins
import rego4k.compiler.compiled.CompiledPolicy
import rego4k.compiler.compiled.CompiledQuery
import rego4k.compiler.compiled.RuleNode
import rego4k.errors.RegoException
import rego4k.evaluator.contexts.Ctx
import rego4k.evaluator.contexts.Env
import rego4k.evaluator.contexts.QueryState
import rego4k.evaluator.rules.NodeRule
import rego4k.evaluator.trampolines.Trampoline
import rego4k.evaluator.tracers.NodeKind
import rego4k.evaluator.tracers.Tracer
import rego4k.evaluator.tracers.Tracing
import rego4k.values.Value
import rego4k.evaluator.rules.indexes.RuleIndex
import java.time.Instant
import java.util.IdentityHashMap

/**
 * The rest of the evaluation after a body or an expression succeeds. The solution is in the [Env] bindings.
 * Return true to get the next solution. Return false to stop the enumeration. See [Evaluator].
 *
 * It is a `fun interface`, not a suspend function type: a call of a suspend lambda makes a copy of the lambda, but a
 * call of a `fun interface` does not.
 */
internal fun interface Continuation {
    suspend operator fun invoke(): Boolean
}

/** The rest of the evaluation after a step gives a [value], for example the value of a term. See [Continuation]. */
internal fun interface ValueContinuation<in V> {
    suspend operator fun invoke(value: V): Boolean
}

/**
 * Evaluates compiled queries against a [CompiledPolicy], its base data and the given builtins.
 * The class holds the state. The other files of this package hold the evaluation as extension functions, one file
 * for each part: `Bodies.kt`, `Queries.kt`, `With.kt`, `Terms.kt`, `Calls.kt` and `Unification.kt`. The package
 * `documents` reads the data document, and the package `rules` evaluates rules.
 *
 * The evaluator uses continuation-passing style (CPS). An evaluation function does not return a list of solutions.
 * It calls a continuation `k` one time for each solution, then returns. For a body, `k` is a [Continuation], and the
 * solution is in the [Env]. For a term, `k` is a [ValueContinuation], and the solution is the value of the term.
 *
 * ```rego
 * some user in input.users
 * user.admin
 * # evalBody(body, 0, ctx, env, k) evaluates `some user in input.users`. For each user:
 * #   1. It binds `user` in the env.
 * #   2. It calls its continuation, evalBody(body, 1, ctx, env, k). This evaluates `user.admin`.
 * #      If `user.admin` is true, it calls k with the solution. If not, it returns true and gives no solution.
 * #   3. It undoes the binding of `user`. This is the backtracking: then it binds the next user.
 * ```
 *
 * The return value tells the caller if it must continue:
 * - If `k` returns true, the caller continues to the next solution. When it has no more solutions, it returns true.
 * - If `k` returns false, the caller stops at once and returns false. Its caller stops too, and so on to the top.
 *
 * Thus a check that needs only one solution, for example `not`, gives a `k` that records the solution and returns false.
 * An undefined term or a failed expression does not call `k`. It returns true, because the search can continue.
 *
 * Each solution is a nested call, and a rule continues the query at its first value (see
 * [rego4k.evaluator.rules.evalCompleteRules]). Thus the depth of the calls grows with the number of expressions and
 * with the depth of the rules that a query reads. The evaluation functions are suspend functions, and
 * [Trampoline.run] runs them: when the JVM stack gets deep, the trampoline moves the frames to the heap. Thus the depth
 * of an input has no limit, as in OPA, where Go's stacks grow. [evalBody], [unifyItems],
 * [evalList], and the first value of a complete rule or a function each do a [rego4k.evaluator.trampolines.checkpoint].
 * Each cycle of nested calls goes through one of them.
 *
 * ```rego
 * allow if {
 *     r := data.p.roles[_]      # 1. evalBody(body, 0) evaluates the ref. The rules of roles give their value,
 *                               #    and the ref binds r to each member in turn.
 *     r == "admin"              # 2. For each r: evalBody(body, 1) does a checkpoint, then compares. For "dev", it
 *                               #    fails and returns true. The ref undoes the binding and binds the next member.
 * }
 * # Each call above is a call of a suspend function. It runs on the JVM stack. After 20 checkpoints, the trampoline
 * # bounces: the calls return at once, and their frames wait on the heap. The trampoline then resumes the last frame
 * # on an empty stack. When it returns, its caller continues, in a loop of the coroutine library.
 * ```
 *
 * A [Tracer] gets each step of the evaluation (see [rego4k.evaluator.tracers.TraceEvent]). Without a tracer, [tracing]
 * is null, and each place that makes an event only examines it. A traced step runs in a function of its own, so that
 * the functions without a tracer keep their tail calls.
 */
class Evaluator internal constructor(
    internal val policy: CompiledPolicy,
    internal val builtins: Builtins,
    internal val baseData: Value,
    tracer: Tracer?,
) {
    /** The trace of the evaluation, or null if it has no [Tracer]. See [Tracing]. */
    internal val tracing = tracer?.let(::Tracing)

    internal val root: RuleNode get() = policy.root

    /** The memo for [rego4k.evaluator.documents.appearsInData]. It does not depend on a [Ctx], so the evaluator keeps it for all queries. */
    internal val appearsInDataMemo = IdentityHashMap<RuleNode, Boolean>()

    /** The memo for [rego4k.evaluator.rules.nodeRules]. It does not depend on a [Ctx], so the evaluator keeps it for all queries. */
    internal val nodeRulesMemo = IdentityHashMap<RuleNode, List<NodeRule>>()

    /** The memo of the rule index of each node (see [rego4k.evaluator.rules.candidates]). It does not depend on a [Ctx], so the evaluator keeps it for all queries. */
    internal val ruleIndexMemo = IdentityHashMap<RuleNode, RuleIndex>()

    /**
     * Evaluates [query] and returns one map of bindings for each solution, in the order of the solutions, in a [QueryResult].
     * A map holds only the result vars that the solution binds. As in OPA, two solutions with the same bindings give
     * two maps. As in OPA's `rego` package, the compiler adds the checks of the captured values to the query
     * (see [rego4k.compiler.QueryCaptures]). Each builtin of the query gets the [timestamp].
     *
     * ```rego
     * x := [1, 2, 2][_]
     * # The solutions are {x: 1}, {x: 2} and {x: 2}. The result is [{x: 1}, {x: 2}, {x: 2}].
     * ```
     */
    fun query(query: CompiledQuery, input: Value?, timestamp: Instant, strict: Boolean): QueryResult {
        val state = QueryState(strict, BuiltinContext(builtins, timestamp))
        val ctx = Ctx(
            input = input,
            dataOverrides = emptyList(),
            functionOverrides = emptyMap(),
            query = state
        )
        val env = Env()
        val results = ArrayList<Map<String, Value>>()
        try {
            Trampoline.run {
                evalBodyNode(NodeKind.QUERY, null, query.body, ctx, env) {
                    val row = LinkedHashMap<String, Value>()
                    for (v in query.resultVars) env[v]?.let { row[v] = it }
                    results += row
                    true
                }
            }
        } catch (e: RegoException) {
            tracing?.error(e)
            throw e
        }
        return QueryResult(results, timestamp, state.calledImpureBuiltin)
    }
}
