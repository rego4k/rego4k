package rego4k.evaluator

import rego4k.ast.*
import rego4k.ast.terms.*
import rego4k.builtins.*
import rego4k.compiler.compiled.RuleNode
import rego4k.errors.RegoException
import rego4k.values.*
import rego4k.evaluator.contexts.Ctx
import rego4k.evaluator.contexts.Env
import rego4k.trampolines.checkpoint
import rego4k.evaluator.contexts.FunctionOverride
import rego4k.evaluator.rules.hasFunctions
import rego4k.evaluator.rules.evaluateOnce
import rego4k.evaluator.rules.candidates
import rego4k.evaluator.rules.traceIndex
import rego4k.evaluator.contexts.RuleEvaluation
import rego4k.ast.sources.Location
import rego4k.evaluator.tracers.NodeKind
import rego4k.parser.body

// Calls: builtins, user functions and `with` overrides of functions.

/**
 * The number of input args of the function [name], or null if there is no such function.
 * A call with one more arg gives its result to that arg. See [evalTermExpr].
 *
 * ```rego
 * count                  # 1: the builtin `count` has arity 1
 * data.example.f         # 2, for `f(x, y) := x + y` in `package example`
 * ```
 */
internal fun Evaluator.arityOf(name: String): Int? = policy.functionArity(name) ?: builtins[name]?.arity

/**
 * Evaluates the first [arity] args of [call] and calls the function with each combination of their values.
 * Then gives each result to [k].
 *
 * The evaluator does not print, and `print` always gives `true`. But it evaluates all the values of each arg of
 * `print`, as OPA does: OPA makes a set comprehension of each arg. Thus the errors and the conflicts of an arg occur.
 *
 * ```rego
 * print(input.x)       # true, also if input.x is undefined
 * print(1 / 0)         # true. With strict builtin errors, the query stops with "div: divide by zero".
 * ```
 */
internal suspend fun Evaluator.evalCall(call: Call, arity: Int, ctx: Ctx, env: Env, k: ValueContinuation<Value>): Boolean {
    val name = call.opName
    if (name == "print") return evalPrint(call, ctx, env, k)
    if (call.args.size <= arity) return evalList(call.args, ctx, env) { values -> invoke(name, values, call, ctx, null, k) }
    val output = call.args[arity]
    val args = call.args.subList(0, arity)
    if (!canEval(output, env)) return evalList(args, ctx, env) { values -> invoke(name, values, call, ctx, null, k) }
    return evalList(args + output, ctx, env) { values -> invoke(name, values.dropLast(1), call, ctx, values.last(), k) }
}

/** Evaluates each value of each arg of the `print` [call], and gives `true` to [k]. See [evalCall]. */
private suspend fun Evaluator.evalPrint(call: Call, ctx: Ctx, env: Env, k: ValueContinuation<Value>): Boolean {
    for (arg in call.args) evalTerm(arg, ctx, env) { true }
    return k(Bool.TRUE)
}

/**
 * Calls the function [name] with the values [args]. First it applies a `with` override of [name], if there is one.
 * Then it calls a user function (a name that starts with `data.`), or else a builtin.
 * [expected] is the value of the output argument of the call, if it has one that can be evaluated. A user function
 * uses it (see [callUserFunction]). The caller unifies the result with the output argument in all cases.
 *
 * ```rego
 * count([1, 2]) with count as 7         # Constant override: k(7)
 * count([1, 2]) with count as sum       # Function override: invoke("sum", [[1, 2]]) with no overrides. k(3)
 * data.example.f(1)                     # callUserFunction
 * count([1, 2])                         # callBuiltin
 * ```
 */
internal suspend fun Evaluator.invoke(name: String, args: List<Value>, call: Call, ctx: Ctx, expected: Value?, k: ValueContinuation<Value>): Boolean {
    when (val o = ctx.functionOverrides[name]) {
        is FunctionOverride.Constant -> return k(o.value)
        is FunctionOverride.Function -> if (o.name != name) {
            return invoke(o.name, args, call, ctx.withoutFunctionOverrides(), expected, k)
        }
        null -> {}
    }
    if (name.startsWith("data.")) {
        val path = name.removePrefix("data.").split('.')
        val node = root.find(path)
        if (node != null && node.hasFunctions) {
            return callUserFunction(path, node, args, expected, ctx, k)
        }
    }
    return callBuiltin(name, args, call, ctx, k)
}

/**
 * Calls the builtin [name] and gives each of its results to [k]. A generative builtin, for example `walk`,
 * can give more than one result.
 *
 * If the builtin throws a [BuiltinException] or an [ArithmeticException], the result depends on [QueryState.strict].
 * If strict, the query stops with an error. If not, the call is undefined, and [k] is not called.
 *
 * ```rego
 * x := to_number("abc")
 * # Not strict: x is undefined. Strict: the query stops with "to_number: ..." (eval_builtin_error).
 * ```
 *
 * Any other [RuntimeException] is a bug in the builtin. The query always stops with `eval_internal_error`, also if it is
 * not strict. A panic in an OPA builtin stops the evaluation too. An undefined call is not safe here, because
 * `not deny` would then be true.
 */
private suspend fun Evaluator.callBuiltin(name: String, args: List<Value>, call: Call, ctx: Ctx, k: ValueContinuation<Value>): Boolean {
    val builtin = builtins[name] ?: throw RegoException(RegoException.TYPE, "undefined function $name", call.location)
    val results: List<Value> = try {
        ctx.query.builtinContext.location = call.location
        when (builtin) {
            is Builtin.Pure -> builtin.impl(ctx.query.builtinContext, args)
            is Builtin.Provided -> builtin.impl(ctx.query.builtinContext, args)
            is Builtin.Impure -> {
                ctx.query.calledImpureBuiltin = true
                val context = ctx.query.builtinContext
                context.impureCalls.call(builtin, args) { builtin.impl(context, args) }
            }
        }
    } catch (e: BuiltinHalt) {
        throw e.error
    } catch (e: RegoException) {
        throw e
    } catch (e: BuiltinException) {
        if (ctx.query.strict) {
            throw RegoException(if (e.isTypeError) RegoException.EVAL_TYPE else RegoException.BUILTIN, "$name: ${e.message}", call.location)
        }
        return true
    } catch (e: ArithmeticException) {
        if (ctx.query.strict) throw RegoException(RegoException.BUILTIN, "$name: ${e.message}", call.location)
        return true
    } catch (e: RuntimeException) {
        throw RegoException(RegoException.INTERNAL, "$name: $e", call.location).apply { initCause(e) }
    }
    return if (results.size == 1) k(results[0]) else giveEach(results, k)
}

/** Calls [k] with each of the [values], until [k] returns false. Returns false if [k] returned false. */
private suspend fun giveEach(values: List<Value>, k: ValueContinuation<Value>): Boolean {
    for (v in values) if (!k(v)) return false
    return true
}

/**
 * Calls the user function at the data [path] with [args], and gives its value to [k]. If the value is undefined, [k] is
 * not called. The value is cached in [ctx] for each (function, args), as in OPA (`evalFunc`):
 * - OPA's rule index excludes the rules that cannot hold for [args] (see [candidates]).
 * - For each function rule, the evaluator unifies the arg terms of the head with [args]. If the call has an output
 *   argument with the value [output], the evaluator also unifies the value of the head with it. Then it evaluates the body.
 *   The `else` chain of each rule works as for other rules.
 * - At the first solution, the evaluator calls [k]. Each other solution must give the same value. If not, it is a conflict.
 *   The call of [k] is a nested call, so it does a [checkpoint] first: a chain of functions can be deep.
 * - If all the rules have the same constant value (see [rego4k.evaluator.rules.headConstant]), the evaluator stops after the first solution.
 * - If there is no solution, the value comes from the `default` function, if there is one.
 * - The cache key does not have the output argument, as in OPA. Thus a call with an output argument can cache a value
 *   that another call then uses.
 *
 * ```rego
 * f(x) := x + 1
 * f(x) := x + 2 if x > 10
 * # f(1): the first rule gives 2. The second rule has no solution. The result is 2.
 * # f(11): the rules give 12 and 13. It is a conflict.
 *
 * g(x) := input.values[_]
 * # g(1, 3): the head value is 3 before the body runs. Thus only the item 3 is a solution, and there is no conflict.
 *
 * default limit(_) := 10
 * limit(x) := 20 if x == "big"
 * # limit("small"): the rule has no solution, so the result is the default, 10.
 * ```
 */
internal suspend fun Evaluator.callUserFunction(path: List<String>, node: RuleNode, args: List<Value>, output: Value?, ctx: Ctx, k: ValueContinuation<Value>): Boolean {
    val evaluation: RuleEvaluation = node to args
    ctx.ruleValues[evaluation]?.let { return k(it) }
    return evaluateOnce(evaluation, ctx, { "function data.${path.joinToString(".")}" }) {
        val lookup = candidates(node, args, ctx)
        if (tracing != null) traceIndex(tracing, node, path.map(::Str), lookup.candidates)
        val rules = lookup.candidates.map { it.branches }
        val stopAtFirst = lookup.earlyExit
        var first: Value? = null
        var more = true
        suspend fun solution(v: Value, location: Location?): Boolean {
            ctx.ruleValues.put(evaluation, v)
            if (first == null) {
                first = v
                checkpoint()
                more = k(v)
            } else if (first != v) {
                throw RegoException.conflict(location, "function data.${path.joinToString(".")} produced conflicting values for the same inputs")
            }
            return !stopAtFirst
        }
        for (branches in rules) {
            for (branch in branches) {
                var any = false
                evalFunctionBranch(branch.location, branch.head, branch.body, args, output, ctx) { v -> any = true; solution(v, branch.location) }
                if (any) break
            }
            if (stopAtFirst && first != null) break
        }
        if (first == null) {
            node.rules.firstOrNull { it.kind == RuleKind.FUNCTION && it.isDefault }?.let { d ->
                evalFunctionBranch(d.rule.location, d.rule.head, emptyList(), args, output, ctx) { v -> solution(v, d.rule.location); false }
            }
        }
        more
    }
}

/**
 * Evaluates one branch of a function at [location] with [args]: unifies the arg terms of the [head] with [args], and
 * the value of the [head] with the [output], if the call has one. Then it evaluates the [body], and calls [emit] with
 * each value of the head.
 */
private suspend fun Evaluator.evalFunctionBranch(location: Location?, head: Head, body: Body, args: List<Value>, output: Value?, ctx: Ctx, emit: ValueContinuation<Value>): Boolean {
    val env = Env()
    val value = head.value ?: Scalar(Bool.TRUE)
    val evalBranch = Continuation { evalBodyNode(NodeKind.FUNCTION, location, body, ctx, env) { evalTerm(value, ctx, env, emit) } }
    return unifyItems(head.args!!, args, 0, ctx, env) { if (output == null) evalBranch() else unifyValue(value, output, ctx, env, evalBranch) }
}
