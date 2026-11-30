package rego4k.evaluator

import rego4k.builtins.BuiltinContext
import rego4k.builtins.Builtins
import rego4k.compiler.compiled.CompiledPolicy
import rego4k.compiler.compiled.CompiledQuery
import rego4k.compiler.compiled.RuleNode
import rego4k.evaluator.contexts.Ctx
import rego4k.evaluator.contexts.Env
import rego4k.evaluator.contexts.QueryState
import rego4k.evaluator.rules.NodeRule
import rego4k.values.Value
import java.util.IdentityHashMap

/**
 * The rest of the evaluation after a body or an expression succeeds. The solution is in the [Env] bindings.
 * Return true to get the next solution. Return false to stop the enumeration. See [Evaluator].
 */
internal typealias Continuation = () -> Boolean

/** The rest of the evaluation after a term gives a value. It is the same as [Continuation], but it gets the value. */
internal typealias ValueContinuation = (Value) -> Boolean

/**
 * Evaluates compiled queries against a [CompiledPolicy], its base data and the given builtins.
 * The class holds the state. The other files of this package hold the evaluation as extension functions, one file
 * for each part: `Bodies.kt`, `With.kt`, `Terms.kt`, `Calls.kt` and `Unification.kt`. The package `documents` reads
 * the data document, and the package `rules` evaluates rules.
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
 * #   3. It undoes the binding of `user`.
 * ```
 *
 * The return value tells the caller if it must continue:
 * - If `k` returns true, the caller continues to the next solution. When it has no more solutions, it returns true.
 * - If `k` returns false, the caller stops at once and returns false. Its caller stops too, and so on to the top.
 *
 * Thus a check that needs only one solution, for example `not`, gives a `k` that records the solution and returns false.
 * An undefined term or a failed expression does not call `k`. It returns true, because the search can continue.
 */
class Evaluator internal constructor(
    internal val policy: CompiledPolicy,
    internal val builtins: Builtins,
    internal val baseData: Value,
) {
    internal val root: RuleNode get() = policy.root

    /** The memo for [rego4k.evaluator.documents.appearsInData]. It does not depend on a [Ctx], so the evaluator keeps it for all queries. */
    internal val appearsInDataMemo = IdentityHashMap<RuleNode, Boolean>()

    /** The memo for [rego4k.evaluator.rules.nodeRules]. It does not depend on a [Ctx], so the evaluator keeps it for all queries. */
    internal val nodeRulesMemo = IdentityHashMap<RuleNode, List<NodeRule>>()

    /**
     * Evaluates [query] and returns one map of bindings for each solution, in the order of the solutions.
     * A map holds only the result vars that the solution binds. As in OPA, two solutions with the same bindings give
     * two maps. A `false` value of an expression does not stop the query at once, as in OPA's `rego` package (see [evalQuery]).
     *
     * ```rego
     * x := [1, 2, 2][_]
     * # The solutions are {x: 1}, {x: 2} and {x: 2}. The result is [{x: 1}, {x: 2}, {x: 2}].
     * ```
     */
    fun query(query: CompiledQuery, input: Value?, strict: Boolean = false): List<Map<String, Value>> {
        val ctx = Ctx(
            input = input,
            dataOverrides = emptyList(),
            functionOverrides = emptyMap(),
            query = QueryState(strict, BuiltinContext(builtins))
        )
        val env = Env()
        val results = ArrayList<Map<String, Value>>()
        evalQuery(query.body, 0, 0, ctx, env) {
            val row = LinkedHashMap<String, Value>()
            for (v in query.resultVars) env[v]?.let { row[v] = it }
            results += row
            true
        }
        return results
    }
}
