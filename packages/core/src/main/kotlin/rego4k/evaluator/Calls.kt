package rego4k.evaluator

import rego4k.ast.*
import rego4k.ast.terms.*
import rego4k.builtins.*
import rego4k.compiler.compiled.RuleNode
import rego4k.errors.RegoException
import rego4k.values.*
import rego4k.evaluator.contexts.Ctx
import rego4k.evaluator.contexts.Env
import rego4k.evaluator.contexts.FunctionOverride
import rego4k.evaluator.documents.hasFunctions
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
 * The evaluator does not print. It does not evaluate the args of `print`, and `print` always gives `true`.
 */
internal fun Evaluator.evalCall(call: Call, arity: Int, ctx: Ctx, env: Env, k: ValueContinuation): Boolean {
    val name = call.opName
    if (name == "print") return k(Bool.TRUE)
    if (call.args.size <= arity) return evalList(call.args, ctx, env) { values -> invoke(name, values, call, ctx, null, k) }
    val output = call.args[arity]
    val args = call.args.subList(0, arity)
    if (!canEval(output, env)) return evalList(args, ctx, env) { values -> invoke(name, values, call, ctx, null, k) }
    return evalList(args + output, ctx, env) { values -> invoke(name, values.dropLast(1), call, ctx, values.last(), k) }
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
internal fun Evaluator.invoke(name: String, args: List<Value>, call: Call, ctx: Ctx, expected: Value?, k: ValueContinuation): Boolean {
    when (val o = ctx.functionOverrides[name]) {
        is FunctionOverride.Constant -> return k(o.value)
        is FunctionOverride.Function -> if (o.name != name) {
            return invoke(o.name, args, call, ctx.child(functionOverrides = emptyMap()), expected, k)
        }
        null -> {}
    }
    if (name.startsWith("data.")) {
        val path = name.removePrefix("data.").split('.')
        val node = root.find(path)
        if (node != null && node.hasFunctions) {
            val v = callUserFunction(path, node, args, expected, ctx) ?: return true
            return k(v)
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
private fun Evaluator.callBuiltin(name: String, args: List<Value>, call: Call, ctx: Ctx, k: ValueContinuation): Boolean {
    val builtin = builtins[name] ?: throw RegoException(RegoException.TYPE, "undefined function $name", call.location)
    val results: List<Value> = try {
        builtin.impl(ctx.query.builtinContext, args)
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
    for (r in results) if (!k(r)) return false
    return true
}

/**
 * Calls the user function at the data [path] with [args]. Returns its value, or null if it is undefined.
 * The result is cached in [ctx] for each (path, args).
 *
 * For each function rule, the evaluator unifies the arg terms of the head with [args], then evaluates the body.
 * The `else` chain of each rule works as for other rules (see [evalRuleChain]).
 * All the solutions of all the rules must give the same value. If not, it is a conflict.
 * If there is no solution, the value comes from the `default` function, if there is one.
 * If the function needs itself, also in a `with` context, the evaluator stops with a recursion error.
 *
 * ```rego
 * f(x) := x + 1
 * f(x) := x + 2 if x > 10
 * # f(1): the first rule gives 2. The second rule has no solution. The result is 2.
 * # f(11): the rules give 12 and 13. It is a conflict.
 *
 * first([a, _]) := a
 * # first([1, 2]): the arg pattern [a, _] binds a = 1. The result is 1. first(5) is undefined.
 *
 * default limit(_) := 10
 * limit(x) := 20 if x == "big"
 * # limit("small"): the rule has no solution, so the result is the default, 10.
 * ```
 */
internal fun Evaluator.callUserFunction(path: List<String>, node: RuleNode, args: List<Value>, expected: Value?, ctx: Ctx): Value? =
    ctx.functionResults.getOrCompute(Triple(path, args, expected)) {
        if (!ctx.query.inProgress.add(node)) throw RegoException(RegoException.RECURSION, "function data.${path.joinToString(".")} is recursive")
        try { functionValue(path, node, args, expected, ctx) } finally { ctx.query.inProgress.remove(node) }
    }

/**
 * The value of the function at [path] for [args], or null. See [callUserFunction].
 *
 * If the call has an output argument with the value [expected], a branch gives a value only if it is [expected], as in OPA.
 * OPA unifies the output argument with the value of the head before it evaluates the body. Thus a function that
 * gives more than one value is not a conflict, if only one of its values is [expected]:
 * ```rego
 * f(x) := input.values[_]                 # one value for each item
 * data.p.f(1, 3)                          # true if 3 is an item: no conflict, as in OPA
 * data.p.f(1, y)                          # y is unbound: a conflict if input.values has two different items
 * ```
 * A branch whose value is not [expected] gives no result, so the next `else` branch or the `default` rule can apply.
 */
private fun Evaluator.functionValue(path: List<String>, node: RuleNode, args: List<Value>, expected: Value?, ctx: Ctx): Value? {
    val rules = node.rules.filter { it.kind == RuleKind.FUNCTION }
    var result: Value? = null
    for (r in rules.filter { !it.isDefault }) {
        for (branch in r.elseChain) {
            var any = false
            val env = Env()
            unifyItems(branch.head.args!!, args, 0, ctx, env) {
                evalBody(branch.body, 0, ctx, env) {
                    evalTerm(branch.head.value ?: Scalar(Bool.TRUE), ctx, env) { v ->
                        if (expected != null && v != expected) return@evalTerm true
                        any = true
                        if (result != null && result != v) throw RegoException.conflict(
                            r.rule.location, "function data.${path.joinToString(".")} produced conflicting values for the same inputs",
                        )
                        result = v
                        true
                    }
                }
            }
            if (any) break
        }
    }
    if (result == null) {
        rules.firstOrNull { it.isDefault }?.let { d ->
            evalTerm(d.rule.head.value ?: Scalar(Bool.TRUE), ctx, Env()) { v -> if (expected == null || v == expected) result = v; false }
        }
    }
    return result
}
