package rego4k.eval

import rego4k.ast.*
import rego4k.ast.term.*
import rego4k.builtin.*
import rego4k.compile.RuleNode
import rego4k.error.RegoException
import rego4k.values.*

// Calls: builtins, user functions and `with` overrides of functions.

internal fun Evaluator.arityOf(name: String): Int? {
    if (name.startsWith("data.")) {
        val node = root.find(name.removePrefix("data.").split('.'))
        node?.rules?.firstOrNull { it.kind == RuleKind.FUNCTION }?.let { return it.arity }
    }
    return builtins[name]?.arity
}

/** Evaluates the first [arity] args of [call] and calls the function. Then gives the result to [k]. */
internal fun Evaluator.evalCall(call: Call, arity: Int, ctx: Ctx, env: Env, k: ValueContinuation): Boolean {
    val name = call.opName
    if (name == "print") {
        // `print` never fails. It prints an undefined arg as `<undefined>`.
        return k(Bool.TRUE)
    }
    val args = if (call.args.size > arity) call.args.subList(0, arity) else call.args
    return evalList(args, ctx, env) { values -> invoke(name, values, call, ctx, k) }
}

internal fun Evaluator.invoke(name: String, args: List<Value>, call: Call?, ctx: Ctx, k: ValueContinuation): Boolean {
    when (val o = ctx.functionOverrides[name]) {
        is FunctionOverride.Constant -> return k(o.value)
        is FunctionOverride.Function -> if (o.name != name) {
            val inner = ctx.child(functionOverrides = emptyMap())
            return invoke(o.name, args, call, inner, k)
        }
        null -> {}
    }
    if (name.startsWith("data.")) {
        val path = name.removePrefix("data.").split('.')
        val node = root.find(path)
        if (node != null && node.rules.any { it.kind == RuleKind.FUNCTION }) {
            val v = callFunction(path, node, args, ctx) ?: return true
            return k(v)
        }
    }
    val builtin = builtins[name] ?: throw RegoException(RegoException.TYPE, "undefined function $name", call?.location)
    val results: List<Value> = try {
        builtin.impl(ctx.query.builtinContext, args)
    } catch (e: BuiltinHalt) {
        throw e.error
    } catch (e: RegoException) {
        throw e
    } catch (e: BuiltinException) {
        if (ctx.query.strict) {
            throw RegoException(if (e.isTypeError) RegoException.EVAL_TYPE else RegoException.BUILTIN, "$name: ${e.message}", call?.location)
        }
        return true
    } catch (e: ArithmeticException) {
        if (ctx.query.strict) throw RegoException(RegoException.BUILTIN, "$name: ${e.message}", call?.location)
        return true
    }
    for (r in results) if (!k(r)) return false
    return true
}

internal fun Evaluator.callFunction(path: List<String>, node: RuleNode, args: List<Value>, ctx: Ctx): Value? =
    ctx.functionResults.getOrCompute(path to args) { computeFunction(path, node, args, ctx) }

internal fun Evaluator.computeFunction(path: List<String>, node: RuleNode, args: List<Value>, ctx: Ctx): Value? {
    val rules = node.rules.filter { it.kind == RuleKind.FUNCTION }
    var result: Value? = null
    val fname = "data." + path.joinToString(".")
    for (r in rules.filter { !it.isDefault }) {
        for (rule in r.elseChain) {
            var any = false
            val env = Env()
            unifyArgs(rule.head.args!!, args, 0, ctx, env) {
                evalBody(rule.body, 0, ctx, env) {
                    any = true
                    evalTerm(rule.head.value ?: Scalar(Bool.TRUE), ctx, env) { v ->
                        if (result != null && result != v)
                            throw RegoException.conflict(r.rule.location, "function $fname produced conflicting values for the same inputs")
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
            evalTerm(d.rule.head.value ?: Scalar(Bool.TRUE), ctx, Env()) { result = it; false }
        }
    }
    return result
}

internal fun Evaluator.unifyArgs(terms: List<Term>, args: List<Value>, i: Int, ctx: Ctx, env: Env, k: Continuation): Boolean {
    if (i == terms.size) return k()
    return unifyValue(terms[i], args[i], ctx, env) { unifyArgs(terms, args, i + 1, ctx, env, k) }
}
