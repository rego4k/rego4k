package rego4k.eval

import rego4k.error.RegoException
import rego4k.values.RegoText
import rego4k.ast.*
import rego4k.ast.term.*
import rego4k.ast.exprkind.*
import rego4k.values.*

// Terms: variables, collections, comprehensions, template strings and lists of terms.

internal fun Evaluator.evalTerm(t: Term, ctx: Ctx, env: Env, k: ValueContinuation): Boolean = when (t) {
    is Scalar -> k(t.value)
    is Var -> {
        val v = env[t.name]
        when {
            v != null -> k(v)
            t.name == "input" -> ctx.input?.let(k) ?: true
            t.name == "data" -> docValue(emptyList(), ctx)?.let(k) ?: true
            else -> throw RegoException(RegoException.INTERNAL, "var ${t.name} is unbound")
        }
    }
    is Ref -> evalRef(t, ctx, env, k)
    is ArrayTerm -> evalList(t.items, ctx, env) { k(Arr(it)) }
    is SetTerm -> evalList(t.items, ctx, env) { k(SetV(it)) }
    is ObjectTerm -> evalList(t.entries.flatMap { listOf(it.first, it.second) }, ctx, env) { vs ->
        k(Obj((vs.indices step 2).map { vs[it] to vs[it + 1] }))
    }
    is ArrayCompr -> {
        val out = ArrayList<Value>()
        evalBody(t.body, 0, ctx, env) { evalTerm(t.head, ctx, env) { out += it; true } }
        k(Arr(out))
    }
    is SetCompr -> {
        val out = ArrayList<Value>()
        evalBody(t.body, 0, ctx, env) { evalTerm(t.head, ctx, env) { out += it; true } }
        k(SetV(out))
    }
    is ObjectCompr -> {
        val out = LinkedHashMap<Value, Value>()
        evalBody(t.body, 0, ctx, env) {
            evalTerm(t.key, ctx, env) { key ->
                evalTerm(t.value, ctx, env) { value ->
                    val prev = out.put(key, value)
                    if (prev != null && prev != value) throw RegoException.conflict(null, "object keys must be unique")
                    true
                }
            }
        }
        k(Obj(out.toList()))
    }
    is Call -> {
        val arity = arityOf(t.opName) ?: t.args.size
        evalCall(t, arity, ctx, env, k)
    }
    is TemplateString -> evalTemplate(t, 0, StringBuilder(), ctx, env, k)
}

internal fun Evaluator.evalTemplate(t: TemplateString, i: Int, sb: StringBuilder, ctx: Ctx, env: Env, k: ValueContinuation): Boolean {
    if (i == t.parts.size) return k(Str(sb.toString()))
    val part = t.parts[i]
    if (part is String) {
        val len = sb.length
        sb.append(part)
        val r = evalTemplate(t, i + 1, sb, ctx, env, k)
        sb.setLength(len)
        return r
    }
    val values = ArrayList<Value>()
    if (part is Expr) {
        val term = (part.kind as TermExpr).term
        applyWiths(part.with, 0, ctx, ctx, env) { c -> evalTerm(term, c, env) { values += it; true } }
    } else evalTerm(part as Term, ctx, env) { values += it; true }
    val text = when {
        values.isEmpty() -> "<undefined>"
        else -> values.first().let { if (it is Str) it.value else RegoText.format(it) }
    }
    val len = sb.length
    sb.append(text)
    val r = evalTemplate(t, i + 1, sb, ctx, env, k)
    sb.setLength(len)
    return r
}

/** Evaluates [terms] in an order that lets refs bind the vars that later terms use, for example `x == a[x]`. */
internal fun Evaluator.evalList(terms: List<Term>, ctx: Ctx, env: Env, k: (List<Value>) -> Boolean): Boolean {
    val acc = arrayOfNulls<Value>(terms.size)
    val done = BooleanArray(terms.size)
    fun go(remaining: Int): Boolean {
        if (remaining == 0) return k(acc.map { it!! })
        var idx = -1
        for (i in terms.indices) if (!done[i] && canEval(terms[i], env)) { idx = i; break }
        if (idx < 0) idx = done.indexOfFirst { !it }
        done[idx] = true
        val r = evalTerm(terms[idx], ctx, env) { acc[idx] = it; go(remaining - 1) }
        done[idx] = false
        return r
    }
    return go(terms.size)
}
