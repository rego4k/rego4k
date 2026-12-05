package rego4k.evaluator

import rego4k.builtins.contexts.BuiltinContext
import rego4k.builtins.contexts.ProvidedValues
import rego4k.compiler.compiled.CompiledPolicy
import rego4k.compiler.compiled.CompiledQuery
import rego4k.evaluator.rules.RuleIndexes
import rego4k.evaluator.tracers.Tracer
import rego4k.evaluator.tracers.TracingEvaluation
import rego4k.values.Value

/**
 * Evaluates the compiled queries of a policy. `Rego` gets it as a part, so that a user can replace it or decorate it.
 * `Evaluator()` gives [RegoEvaluator], the evaluator of rego4k.
 */
interface Evaluator {
    /**
     * Evaluates [query] against [policy], with its [ruleIndexes], the [input] and the base [data]. Each builtin gets the
     * [context], which also holds the builtins. If [strict] is true, an error of a builtin stops the query. If it is false,
     * the call is undefined. The [tracer] gets each step of the evaluation, if it is not null.
     */
    fun query(
        policy: CompiledPolicy,
        ruleIndexes: RuleIndexes,
        query: CompiledQuery,
        input: Value?,
        data: Value,
        context: BuiltinContext,
        strict: Boolean,
        tracer: Tracer?,
    ): QueryResult

    companion object {
        /** The evaluator of rego4k. */
        @JvmStatic
        @JvmName("create")
        operator fun invoke(): Evaluator = RegoEvaluator
    }
}

/**
 * The evaluator of rego4k (see [Evaluator]). It has no state: it makes an [Evaluation] for each query, or a
 * [TracingEvaluation] for a query with a tracer. Thus the choice of the class happens one time for each query, and an
 * evaluation without a tracer has no checks for the trace in its steps (see [Evaluation]).
 *
 * The [Evaluation], its continuations and its packages are not parts that a user can replace one by one: they share the
 * state of one evaluation and the order of its steps. A user replaces or decorates the whole evaluator.
 */
object RegoEvaluator : Evaluator {
    override fun query(
        policy: CompiledPolicy,
        ruleIndexes: RuleIndexes,
        query: CompiledQuery,
        input: Value?,
        data: Value,
        context: BuiltinContext,
        strict: Boolean,
        tracer: Tracer?,
    ): QueryResult {
        // Each branch calls `query` on its own class. If the branches gave one `Evaluation`, the JVM would load
        // `TracingEvaluation` to verify this function. Then the JIT compiler must examine the class of the evaluation at
        // each step of the trace (see `Evaluation`).
        if (tracer == null) return Evaluation(policy, context.builtins, data, ruleIndexes, context.meter).query(query, input, context, strict)
        return TracingEvaluation(policy, context.builtins, data, ruleIndexes, context.meter, tracer).query(query, input, context, strict)
    }
}

/**
 * The result of one query: one map of bindings for each of the [solutions], the [provided] values that the query read,
 * and whether the query [calledImpureBuiltin].
 *
 * [expressions] has the value of each expression of the query in each solution, as OPA's `rego` package gives them
 * (`Result.Expressions`). An expression that captures no value, for example `x = 1`, has the value `true`.
 *
 * If [calledImpureBuiltin] is false, the same policy, input, data and [provided] values give the same solutions. If it
 * is true, the solutions can also depend on randomness or the network (see `Builtin.Impure`). A call counts if the
 * evaluator called the impure builtin, even if the call gave an error or no value. A call that a `with` replaces does
 * not count, because the evaluator does not call the builtin. In the same way, a provided value counts only if a
 * builtin read it.
 */
class QueryResult(val solutions: List<Map<String, Value>>, val expressions: List<List<Value>>, val provided: ProvidedValues, val calledImpureBuiltin: Boolean)
