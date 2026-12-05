package rego4k.partial.evaluation

import rego4k.ast.Expr
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.Term
import rego4k.ast.terms.Var
import rego4k.ast.terms.refToName
import rego4k.builtins.Builtin
import rego4k.builtins.BuiltinException
import rego4k.builtins.BuiltinHalt
import rego4k.errors.RegoException
import rego4k.partial.forms.OpaNode
import rego4k.partial.forms.OpaRule
import rego4k.partial.saves.SaveStack
import rego4k.partial.saves.SupportRule
import rego4k.partial.terms.terms
import rego4k.partial.terms.termVars
import rego4k.partial.terms.valueOf
import rego4k.ast.terms.TEMPLATE_STRING
import rego4k.values.Arr
import rego4k.values.Bool
import rego4k.values.Null
import rego4k.values.Num
import rego4k.values.RegoText
import rego4k.values.SetV
import rego4k.values.Str
import rego4k.values.Value

// The calls of the partial evaluator: user functions (OPA's `evalFunc`) and builtins (OPA's `evalBuiltin`).

/** Evaluates the call [terms]: the operator, then the args. A call with an extra arg unifies the result with it. */
fun Eval.evalCall(terms: List<Term>, iter: Iter) {
    val op = terms[0] as Ref
    val mock = s.mock(refToName(op))
    if (mock is Ref && s.arity(refToName(mock)) != null) {
        s.mocks += ArrayList<Map<String, Term>>()
        try {
            return evalCall(listOf<Term>(mock) + terms.drop(1)) {
                val group = s.mocks.removeAt(s.mocks.lastIndex)
                try {
                    iter()
                } finally {
                    s.mocks += group
                }
            }
        } finally {
            s.mocks.removeAt(s.mocks.lastIndex)
        }
    }
    if (mock != null) return evalCallValue(s.arity(refToName(op))!!, terms, mock, iter)
    if ((op.head as? Var)?.name == "data") {
        val node = op.path.fold(s.tree as OpaNode?) { n, k -> (k as? Scalar)?.let { n?.child(it.value) } } ?: return
        if (node.all.isEmpty()) return
        return EvalFunc(this, terms, node).eval(iter)
    }
    val name = refToName(op)
    if (name == TEMPLATE_STRING_NAME) {
        if (unknownExpr(expr, bindings)) return saveCall(1, terms, iter)
        return evalTemplateString(terms.drop(1), iter)
    }
    val builtin = s.builtins[name] ?: throw RegoException(RegoException.TYPE, "undefined function $name", expr.location)
    if (unknownExpr(expr, bindings)) return saveCall(builtin.arity, terms, iter)
    evalBuiltin(builtin, terms.drop(1), iter)
}

/** The name of the function that OPA's compiler makes of a template string. */
val TEMPLATE_STRING_NAME = refToName(TEMPLATE_STRING)

/**
 * Evaluates the call of a template string (OPA's `builtinTemplateString`): a string is its text, a number, a boolean
 * and null are their Rego text, and a set of a placeholder gives the text of its element, or `<undefined>` if it is
 * empty. A placeholder with more than one value is a conflict.
 */
private fun Eval.evalTemplateString(args: List<Term>, iter: Iter) {
    val parts = (valueOf(bindings.plug(args[0])) as? Arr)?.items ?: return
    val texts = parts.map { part ->
        when (part) {
            is Str -> listOf(part.value)
            is Num, is Bool, is Null -> listOf(RegoText.format(part))
            is SetV -> if (part.isEmpty()) listOf("<undefined>") else part.map { if (it is Str) it.value else RegoText.format(it) }
            else -> throw RegoException(RegoException.INTERNAL, "illegal argument type: ${part.typeName}", expr.location)
        }
    }
    if (texts.any { it.size > 1 }) throw RegoException(RegoException.CONFLICT, "template-strings must not produce multiple outputs", expr.location)
    val text = Scalar(Str(texts.joinToString("") { it.single() }))
    if (args.size == 1) iter() else unify(args[1], text, iter)
}

/** The call [terms] of a function that a `with` modifier replaces with the value [mock]. */
private fun Eval.evalCallValue(arity: Int, terms: List<Term>, mock: Term, iter: Iter) {
    if (terms.size == arity + 2) return unify(terms.last(), mock, iter)
    if (mock != Eval.FALSE) iter()
}

/**
 * Calls the [builtin] with the plugged [args]. Each operand of the input args must be a value. An error of the
 * builtin makes the call undefined, as in OPA, unless the evaluation is strict.
 */
private fun Eval.evalBuiltin(builtin: Builtin, args: List<Term>, iter: Iter) {
    val operands = args.map { bindings.plug(it) }
    val end = minOf(operands.size, builtin.arity)
    val values = operands.take(end).map { valueOf(it) ?: throw RegoException(RegoException.INTERNAL, "${builtin.name}: operand ${operands.indexOf(it) + 1} requires evaluation", expr.location) }
    val context = s.builtinContext
    val results: List<Value> = try {
        context.location = expr.location
        when (builtin) {
            is Builtin.Pure -> builtin.impl(context, values)
            is Builtin.Provided -> builtin.impl(context, values)
            is Builtin.Impure -> builtin.impl(context, values)
        }
    } catch (e: BuiltinHalt) {
        throw e.error
    } catch (e: RegoException) {
        throw e
    } catch (e: BuiltinException) {
        if (s.strict) throw RegoException(if (e.isTypeError) RegoException.EVAL_TYPE else RegoException.BUILTIN, "${builtin.name}: ${e.message}", expr.location)
        return
    } catch (e: ArithmeticException) {
        if (s.strict) throw RegoException(RegoException.BUILTIN, "${builtin.name}: ${e.message}", expr.location)
        return
    }
    for (output in results) {
        when {
            operands.size == builtin.arity -> if (output != rego4k.values.Bool.FALSE) iter()
            else -> unify(args[end], Scalar(output), iter)
        }
    }
}

/** The evaluation of a call of the user function at [node] (OPA's `evalFunc`). */
private class EvalFunc(private val e: Eval, private val terms: List<Term>, private val node: OpaNode) {
    private val argCount = node.all.first().args?.size ?: 0

    fun eval(iter: Iter) {
        if (node.rules.any { it.elses.isNotEmpty() } && e.unknownExpr(e.expr, e.bindings)) return e.saveCall(argCount, terms, iter)
        val default = node.default
        val mustGenerateSupport = default != null && (default.args!!.size != terms.size - 1 || default.value != Eval.FALSE)
        val ref = (terms[0] as Ref).terms()
        if (mustGenerateSupport || e.s.inlining.shallow || e.s.inlining.disabled(ref, false)) {
            val unknown = e.unknownRef(ref, e.bindings) || (1..argCount).any { e.unknown(terms[it], e.bindings) }
            if (unknown) return partialEvalSupport(iter)
        }
        evalValue(iter)
    }

    private fun evalValue(iter: Iter) {
        var prev: Term? = null
        for (rule in node.rules) {
            var next = evalOneRule(iter, rule, prev)
            if (next == null) {
                for (branch in rule.elses) {
                    next = evalOneRule(iter, branch, prev)
                    if (next != null) break
                }
            }
            if (next != null) prev = next
        }
        val d = node.default
        if (d != null && prev == null) evalOneRule(iter, d, null)
    }

    private fun evalOneRule(iter: Iter, rule: OpaRule, previous: Term?): Term? {
        val args = rule.args!! + if (terms.size - 1 == rule.args.size + 1) listOf(rule.value!!) else emptyList()
        val child = e.child(rule.body)
        var prev = previous
        var result: Term? = null
        child.biunifyTerms(terms.drop(1), args, e.bindings, child.bindings, 0) {
            child.run {
                val noOutputCapture = rule.args.size == terms.size - 1
                if (noOutputCapture && e.s.saveSet.contains(rule.value!!, child.bindings)) {
                    return@run e.saveExpr(Expr(TermExpr(rule.value)), child.bindings, iter)
                }
                val value = child.bindings.plug(rule.value!!)
                result = value
                if (noOutputCapture && value == Eval.FALSE) {
                    val p = prev
                    if (p != null && p != value) throw RegoException.conflict(null, "functions must not produce multiple outputs for same inputs")
                    prev = value
                    return@run
                }
                prev = value
                iter()
            }
        }
        return result
    }

    private fun partialEvalSupport(iter: Iter) {
        val path = e.namespaceRef((terms[0] as Ref).terms())
        if (!e.s.support.exists(path)) {
            node.all.forEach { partialEvalSupportRule(it, path) }
        }
        if (!e.s.support.exists(path)) return
        e.saveCall(argCount, listOf<Term>(Ref(path[0], path.drop(1))) + terms.drop(1), iter)
    }

    private fun partialEvalSupportRule(rule: OpaRule, path: List<Term>) {
        val child = e.child(rule.body)
        e.s.saveStack.pushQuery(emptyList())
        val args = rule.args!!.flatMap { termVars(it) }
        e.s.saveSet.push(args, child.bindings)
        try {
            child.run {
                val current = e.s.saveStack.popQuery()
                val body = SaveStack.plug(current, e.caller.bindings)
                if (e.s.passesTypeCheck(body)) {
                    val ruleRef = listOf<Term>(Var(((rule.ref[rule.pkg.size] as Scalar).value as Str).value)) + rule.ref.drop(rule.pkg.size + 1)
                    val name = if (ruleRef.size == 1) (ruleRef[0] as Var).name else null
                    val value = child.bindings.plugNamespaced(rule.value!!, e.caller.bindings)
                    val headArgs = rule.args.map { child.bindings.plugNamespaced(it, e.caller.bindings) }
                    e.s.support.insert(path, SupportRule(name, ruleRef, headArgs, null, value, body, rule.isDefault))
                }
                e.s.saveStack.pushQuery(current)
            }
        } finally {
            e.s.saveSet.pop()
            e.s.saveStack.popQuery()
        }
    }
}
