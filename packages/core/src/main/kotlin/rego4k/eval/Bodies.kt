package rego4k.eval

import rego4k.ast.*
import rego4k.ast.term.*
import rego4k.ast.exprkind.*
import rego4k.values.*

// Bodies and expressions: the order of evaluation, `with`, `not`, `every`, `and` and `or`.

internal fun Evaluator.evalBody(body: Body, i: Int, ctx: Ctx, env: Env, k: K): Boolean {
    if (i == body.size) return k()
    return evalExpr(body[i], ctx, env) { evalBody(body, i + 1, ctx, env, k) }
}

internal fun Evaluator.evalExpr(e: Expr, ctx: Ctx, env: Env, k: K): Boolean {
    if (e.with.isNotEmpty()) return applyWiths(e.with, 0, ctx, ctx, env) { c -> evalExprNoWith(e, c, env, k) }
    return evalExprNoWith(e, ctx, env, k)
}

internal fun Evaluator.evalExprNoWith(e: Expr, ctx: Ctx, env: Env, k: K): Boolean {
    if (e.negated) {
        var found = false
        evalExprKind(e, ctx, env) { found = true; false }
        return if (found) true else k()
    }
    return evalExprKind(e, ctx, env, k)
}

/** Evaluates the values of [withs] in [outer] and adds them to [inner]. Then calls [body] with the result. */
internal fun Evaluator.applyWiths(withs: List<With>, i: Int, outer: Ctx, inner: Ctx, env: Env, body: (Ctx) -> Boolean): Boolean {
    if (i == withs.size) return body(inner)
    val w = withs[i]
    val target = w.target
    val headName = (target.head as Var).name
    val targetPath = target.path.map { (it as Scalar).value }

    // Function mocks
    val fnTarget: String? = when {
        headName == "data" && isFunctionPath(targetPath) -> "data." + targetPath.joinToString(".") { (it as Str).value }
        headName != "data" && headName != "input" -> refToName(target)
        else -> null
    }
    if (fnTarget != null) {
        val replacement = functionReference(w.value, env)
        if (replacement != null) {
            val c = Ctx(inner.input, inner.dataOverrides, inner.funcOverrides + (fnTarget to FuncOverride.Function(replacement)), inner.shared)
            return applyWiths(withs, i + 1, outer, c, env, body)
        }
        return evalTerm(w.value, outer, env) { v ->
            val c = Ctx(inner.input, inner.dataOverrides, inner.funcOverrides + (fnTarget to FuncOverride.Constant(v)), inner.shared)
            applyWiths(withs, i + 1, outer, c, env, body)
        }
    }
    return evalTerm(w.value, outer, env) { v ->
        val c = if (headName == "input") {
            val newInput = if (targetPath.isEmpty()) v else setPath(inner.input, targetPath, v)
            Ctx(newInput, inner.dataOverrides, inner.funcOverrides, inner.shared)
        } else {
            Ctx(inner.input, inner.dataOverrides + (targetPath to v), inner.funcOverrides, inner.shared)
        }
        applyWiths(withs, i + 1, outer, c, env, body)
    }
}

internal fun Evaluator.isFunctionPath(path: List<Value>): Boolean {
    if (path.any { it !is Str }) return false
    val node = root.find(path.map { (it as Str).value }) ?: return false
    return node.rules.any { it.kind == RuleKind.FUNCTION }
}

/** If [t] names a function (user-defined or builtin), returns its name. */
internal fun Evaluator.functionReference(t: Term, env: Env): String? = when {
    t is Ref && t.headVar?.name == "data" && t.path.all { it is Scalar && it.value is Str } &&
        isFunctionPath(t.path.map { (it as Scalar).value }) -> refToName(t)
    t is Var && !env.isBound(t.name) && t.name in builtins -> t.name
    t is Ref && t.headVar != null && !env.isBound(t.headVar!!.name) && t.path.all { it is Scalar && it.value is Str } &&
        refToName(t) in builtins -> refToName(t)
    else -> null
}

internal fun Evaluator.evalExprKind(e: Expr, ctx: Ctx, env: Env, k: K): Boolean = when (val kind = e.kind) {
    is SomeDecl -> k()
    is SomeIn -> evalTerm(kind.collection, ctx, env) { coll ->
        iterate(coll) { key, value ->
            val kk = kind.key
            if (kk != null) unifyValue(kk, key, ctx, env) { unifyValue(kind.value, value, ctx, env, k) }
            else unifyValue(kind.value, value, ctx, env, k)
        }
    }
    is Every -> evalEvery(kind, ctx, env, k)
    is Block -> if (succeeds { kk -> evalBody(kind.body, 0, ctx, env, kk) }) k() else true
    is Logic -> {
        val left = succeeds { kk -> evalExpr(kind.left, ctx, env, kk) }
        val ok = when (kind) {
            is Logic.And -> left && succeeds { kk -> evalExpr(kind.right, ctx, env, kk) }
            is Logic.Or -> left || succeeds { kk -> evalExpr(kind.right, ctx, env, kk) }
        }
        if (ok) k() else true
    }
    is TermExpr -> evalTermExpr(kind.term, ctx, env, k)
}

/** Returns true if [f] reaches its continuation at least one time. It stops at the first success. */
internal inline fun Evaluator.succeeds(f: (K) -> Boolean): Boolean {
    var found = false
    f { found = true; false }
    return found
}

internal fun Evaluator.evalEvery(every: Every, ctx: Ctx, env: Env, k: K): Boolean {
    var result = true
    var defined = false
    evalTerm(every.domain, ctx, env) { domain ->
        defined = true
        if (domain !is Arr && domain !is Obj && domain !is SetV) { result = false; return@evalTerm false }
        iterate(domain) { key, value ->
            var ok = false
            val step: K = { evalBody(every.body, 0, ctx, env) { ok = true; false } }
            val kk = every.key
            if (kk != null) unifyValue(kk, key, ctx, env) { unifyValue(every.value, value, ctx, env, step) }
            else unifyValue(every.value, value, ctx, env, step)
            if (!ok) result = false
            ok
        }
        false
    }
    return if (defined && result) k() else true
}

internal fun Evaluator.iterate(coll: Value, f: (Value, Value) -> Boolean): Boolean {
    when (coll) {
        is Arr -> coll.items.forEachIndexed { i, v -> if (!f(Num(i), v)) return false }
        is Obj -> for ((key, v) in coll.entries.toList()) if (!f(key, v)) return false
        is SetV -> for (v in coll.toList()) if (!f(v, v)) return false
        else -> {}
    }
    return true
}

internal fun Evaluator.evalTermExpr(t: Term, ctx: Ctx, env: Env, k: K): Boolean {
    if (t is Call) {
        when (t.opName) {
            "eq" -> return unify(t.args[0], t.args[1], ctx, env, k)
            "assign" -> return unify(t.args[0], t.args[1], ctx, env, k)
        }
        val arity = arityOf(t.opName)
        if (arity != null && t.args.size == arity + 1) {
            return evalCall(t, arity, ctx, env) { v -> unifyValue(t.args.last(), v, ctx, env, k) }
        }
    }
    return evalTerm(t, ctx, env) { v -> if (v == Bool.FALSE) true else k() }
}
