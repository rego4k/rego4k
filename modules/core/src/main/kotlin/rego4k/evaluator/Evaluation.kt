package rego4k.evaluator

import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.Head
import rego4k.ast.Rule
import rego4k.ast.exprkinds.Every
import rego4k.ast.terms.Scalar
import rego4k.values.Bool
import rego4k.ast.sources.Location
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.builtins.contexts.BuiltinContext
import rego4k.builtins.Builtins
import rego4k.budgets.BudgetMeter
import rego4k.trampolines.checkpoint
import rego4k.compiler.compiled.CompiledPolicy
import rego4k.compiler.compiled.CompiledQuery
import rego4k.compiler.compiled.RuleNode
import rego4k.evaluator.contexts.Ctx
import rego4k.evaluator.contexts.Env
import rego4k.evaluator.contexts.QueryState
import rego4k.evaluator.rules.RuleIndexes
import rego4k.evaluator.rules.NodeRule
import rego4k.evaluator.rules.unifyKeys
import rego4k.trampolines.Trampoline
import rego4k.evaluator.tracers.TracingEvaluation
import rego4k.values.Value
import java.util.IdentityHashMap
import rego4k.optins.Rego4kVolatile

/**
 * The rest of the evaluation after a body or an expression succeeds. The solution is in the [Env] bindings.
 * Return true to get the next solution. Return false to stop the enumeration. See [Evaluation].
 *
 * It is a `fun interface`, not a suspend function type: a call of a suspend lambda makes a copy of the lambda, but a
 * call of a `fun interface` does not.
 */
@Rego4kVolatile fun interface Continuation {
    suspend operator fun invoke(): Boolean
}

/** The rest of the evaluation after a step gives a [value], for example the value of a term. See [Continuation]. */
@Rego4kVolatile fun interface ValueContinuation<in V> {
    suspend operator fun invoke(value: V): Boolean
}

/**
 * One evaluation of a compiled query against a [CompiledPolicy], its base data and the given builtins. [RegoEvaluator]
 * makes one for each query.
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
 * [evalList], and the first value of a complete rule or a function each do a [rego4k.trampolines.checkpoint].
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
 * The open members of this class are the steps that a trace shows. Here they only evaluate, or they do nothing.
 * [TracingEvaluation] overrides them, and gives each step to a tracer (see [rego4k.evaluator.tracers.TraceEvent]).
 * [RegoEvaluator] chooses the class one time for each query. Thus the evaluation without a tracer has no checks for the trace.
 * If the JVM did not load [TracingEvaluation], the JIT compiler calls these members with no checks of the class.
 */
open class Evaluation @Rego4kVolatile constructor(
    @property:Rego4kVolatile val policy: CompiledPolicy,
    @property:Rego4kVolatile val builtins: Builtins,
    @property:Rego4kVolatile val baseData: Value,
    /** The rule indexes of the [policy]. All the evaluators of a policy share them. */
    @property:Rego4kVolatile val ruleIndexes: RuleIndexes,
    /** The meter of the budget of the query. See [step]. */
    @property:Rego4kVolatile val meter: BudgetMeter,
) {
    @Rego4kVolatile val root: RuleNode get() = policy.root

    /**
     * The memo for [rego4k.evaluator.documents.appearsInData]. It does not depend on a [Ctx], so the evaluator keeps it for all queries.
     * It is internal, because it is a mutable map: a change from outside the evaluator gives wrong results.
     */
    internal val appearsInDataMemo = IdentityHashMap<RuleNode, Boolean>()

    /**
     * Evaluates [query] and returns one map of bindings for each solution, in the order of the solutions, in a [QueryResult].
     * A map holds only the result vars that the solution binds. As in OPA, two solutions with the same bindings give
     * two maps. As in OPA's `rego` package, the compiler adds the checks of the captured values to the query
     * (see [rego4k.compiler.QueryCaptures]). If the query has one expression, the result also has the value of the
     * expression in each solution. Each builtin of the query gets the [context].
     *
     * ```rego
     * x := [1, 2, 2][_]
     * # The solutions are {x: 1}, {x: 2} and {x: 2}. The result is [{x: 1}, {x: 2}, {x: 2}].
     * ```
     */
    open fun query(query: CompiledQuery, input: Value?, context: BuiltinContext, strict: Boolean): QueryResult {
        val state = QueryState(strict, context)
        val ctx = Ctx(
            input = input,
            dataOverrides = emptyList(),
            functionOverrides = emptyMap(),
            query = state
        )
        val env = Env()
        val results = ArrayList<Map<String, Value>>()
        val expressions = ArrayList<List<Value>>()
        Trampoline.run {
            evalQueryBody(query.body, ctx, env) {
                val row = LinkedHashMap<String, Value>()
                for (v in query.resultVars) env[v]?.let { row[v] = it }
                results += row
                expressions += query.values.map { value -> if (value is Var) env[value.name]!! else (value as Scalar).value }
                true
            }
        }
        return QueryResult(results, expressions, context.provided, state.calledImpureBuiltin)
    }

    /** Evaluates the [body] of the query of the evaluation. */
    @Rego4kVolatile open suspend fun evalQueryBody(body: Body, ctx: Ctx, env: Env, k: Continuation): Boolean = evalBody(body, 0, ctx, env, k)

    /** Evaluates one expression. If it has `with` modifiers, the expression runs in a child context. See [applyWiths]. */
    @Rego4kVolatile open suspend fun evalExpr(e: Expr, ctx: Ctx, env: Env, k: Continuation): Boolean {
        if (e.with.isNotEmpty()) return applyWiths(e.with, 0, ctx, ctx, env) { c -> evalExprKind(e, c, env, k) }
        return evalExprKind(e, ctx, env, k)
    }

    /** Evaluates the expression [e] of `not e`. */
    @Rego4kVolatile open suspend fun evalNotExpr(e: Expr, ctx: Ctx, env: Env, k: Continuation): Boolean = evalExpr(e, ctx, env, k)

    /** Evaluates the operand [e] of `and` or `or`. */
    @Rego4kVolatile open suspend fun evalLogicOperand(e: Expr, ctx: Ctx, env: Env, k: Continuation): Boolean = evalExpr(e, ctx, env, k)

    /** Evaluates the [body] of a comprehension. */
    @Rego4kVolatile open suspend fun evalComprehensionBody(body: Body, ctx: Ctx, env: Env, k: Continuation): Boolean = evalBody(body, 0, ctx, env, k)

    /**
     * Evaluates the [body] of the [rule]: a rule, an `else` branch, or a `default` rule with no body. If the evaluation
     * stops after the first solution of the rules, [early] is true.
     */
    @Rego4kVolatile open suspend fun evalRuleBody(rule: Rule, body: Body, early: Boolean, ctx: Ctx, env: Env, k: Continuation): Boolean = evalBody(body, 0, ctx, env, k)

    /**
     * Evaluates the partial rule [r] for the [keys] of a ref: unifies the keys with the head of the rule, then evaluates
     * its body. See [rego4k.evaluator.rules.partialValue].
     */
    @Rego4kVolatile open suspend fun evalPartialRule(r: NodeRule, keys: List<Value?>, ctx: Ctx, env: Env, k: Continuation): Boolean =
        unifyKeys(r, keys, 0, ctx, env) { evalBody(r.branch.body, 0, ctx, env, k) }

    /**
     * Evaluates one branch of a function, the [rule] with the [head] and the [body], for the [args]: unifies the arg
     * terms of the head with [args], and the value of the head with the [output], if the call has one. Then it
     * evaluates the body, and calls [emit] with each value of the head. If the evaluation stops after the first
     * solution of the function, [early] is true.
     */
    @Rego4kVolatile open suspend fun evalFunctionBranch(rule: Rule, head: Head, body: Body, args: List<Value>, output: Value?, early: Boolean, ctx: Ctx, emit: ValueContinuation<Value>): Boolean {
        val env = Env()
        val value = head.value ?: Scalar(Bool.TRUE)
        val evalBranch = Continuation { evalBody(body, 0, ctx, env) { evalTerm(value, ctx, env, emit) } }
        return unifyItems(head.args!!, args, 0, ctx, env) { if (output == null) evalBranch() else unifyValue(value, output, ctx, env, evalBranch) }
    }

    /** Evaluates the expression [e], which is the `every` expression [every]. See [evalEveryDomain]. */
    @Rego4kVolatile open suspend fun evalEvery(e: Expr, every: Every, ctx: Ctx, env: Env, k: Continuation): Boolean = evalEveryDomain(every, ctx, env, k)

    /** The unification of [left] and [right] (`=` or `:=`) in [env] starts. */
    @Rego4kVolatile open fun unifying(left: Term, right: Term, env: Env) {}

    /**
     * The continuation of each value of a ref at [location], which then calls [k]. The ref has the head var [root]
     * and the [path]. The [base] is the value of [root] if it is a local var, or null for `input` and `data`.
     */
    @Rego4kVolatile open fun read(location: Location?, root: String, base: Value?, path: List<Term>, ctx: Ctx, env: Env, k: ValueContinuation<Value>): ValueContinuation<Value> = k

    /** A ref reads the rules of [node] at the data path [prefix], in [ctx]. Their value can be in the cache. */
    @Rego4kVolatile open fun rulesRead(node: RuleNode, prefix: List<Value>, ctx: Ctx) {}

    /** A call calls the function [node] at the data path [path] with [args], in [ctx]. Its value can be in the cache. */
    @Rego4kVolatile open fun functionCalled(node: RuleNode, path: List<String>, args: List<Value>, ctx: Ctx) {}

    /** The builtin [name] at [location] gave its results for the [args]. */
    @Rego4kVolatile open fun builtinCalled(name: String, args: List<Value>, location: Location?) {}

    /** A partial rule gives a value that the value of its rules has already. */
    @Rego4kVolatile open fun partialDuplicate() {}

    /** The rule at [location] gives the [value] at the data path [prefix] and then [path]. */
    @Rego4kVolatile open fun ruleValue(location: Location?, prefix: List<Value>, path: List<Value>, value: Value) {}

    /** The rule at [location] gives the [member] of the set at the data path [prefix] and then [path]. */
    @Rego4kVolatile open fun ruleMember(location: Location?, prefix: List<Value>, path: List<Value>, member: Value) {}
}

/**
 * One step of the evaluation: it spends a step of the budget of the query (see [rego4k.budgets.BudgetMeter]), and does
 * a [checkpoint] of the trampoline. Each cycle of nested calls in the evaluator goes through a step.
 */
@Rego4kVolatile suspend fun Evaluation.step() {
    meter.spend()
    checkpoint()
}
