package rego4k.compilation.safety

import rego4k.ast.terms.*

// The vars that a term binds when the evaluator evaluates it.

/**
 * The vars that the term expression [t] binds: by unification (`x = y`, `x := y`), as the output argument
 * of a call (`count(xs, n)`), or as unbound vars in ref paths (`xs[i]`). Null if [t] cannot be evaluated yet.
 */
internal fun Safety.termOutputs(t: Term, bound: Set<String>): Set<String>? {
    if (t is Call) {
        val name = refToName(t.op)
        if (name == "eq" || name == "assign") {
            val out = mutableSetOf<String>()
            return if (unifySafe(t.args[0], t.args[1], bound, out)) out else null
        }
        val n = arity(name)
        if (n != null && t.args.size == n + 1) {
            val inputs = t.args.dropLast(1)
            if (!inputs.all { evaluable(it, bound) }) return null
            val b = bound + inputs.flatMap { refOutputs(it, bound) }
            val out = mutableSetOf<String>()
            unifyOutputs(t.args.last(), b, out) ?: return null
            return (b - bound) + out
        }
    }
    if (!evaluable(t, bound)) return null
    return refOutputs(t, bound)
}

/**
 * Unifies [a] and [b], and adds the vars that this binds to [out]. This succeeds if at least one side is evaluable
 * and the other side is a pattern. Arrays and objects can also unify element by element, in any safe order.
 */
private fun Safety.unifySafe(a: Term, b: Term, bound: Set<String>, out: MutableSet<String>): Boolean {
    val cur = bound + out
    if (evaluable(a, cur)) {
        val b1 = cur + refOutputs(a, cur)
        if (evaluable(b, b1)) { out += refOutputs(a, cur); out += refOutputs(b, b1); return true }
        val o = mutableSetOf<String>()
        if (unifyOutputs(b, b1, o) != null) { out += refOutputs(a, cur); out += o; return true }
    }
    if (evaluable(b, cur)) {
        val b1 = cur + refOutputs(b, cur)
        val o = mutableSetOf<String>()
        if (unifyOutputs(a, b1, o) != null) { out += refOutputs(b, cur); out += o; return true }
    }
    if (a is ArrayTerm && b is ArrayTerm && a.items.size == b.items.size) {
        val pending = a.items.zip(b.items).toMutableList()
        while (pending.isNotEmpty()) {
            val i = pending.indexOfFirst { (x, y) -> unifySafe(x, y, bound + out, mutableSetOf()) }
            if (i < 0) return false
            val (x, y) = pending.removeAt(i)
            unifySafe(x, y, bound + out, out)
        }
        return true
    }
    if (a is ObjectTerm && b is ObjectTerm && a.entries.size == b.entries.size) {
        val bm = b.entries.toMap()
        val pairs = a.entries.map { (k, v) -> v to (bm[k] ?: return false) }
        return unifySafe(ArrayTerm(pairs.map { it.first }), ArrayTerm(pairs.map { it.second }), bound + out, out)
    }
    return false
}

/** If [t] can bind as a pattern against a value, adds the vars that it binds to [out]. If not, returns null. */
internal fun Safety.unifyOutputs(t: Term, bound: Set<String>, out: MutableSet<String>): Unit? {
    when (t) {
        is Var -> if (t.name !in bound) out += t.name
        is Scalar -> {}
        is ArrayTerm -> t.items.forEach { unifyOutputs(it, bound, out) ?: return null }
        is ObjectTerm -> t.entries.forEach { (k, v) ->
            if (!evaluable(k, bound)) return null
            unifyOutputs(v, bound, out) ?: return null
        }
        else -> { if (!evaluable(t, bound + out)) return null; out += refOutputs(t, bound + out) }
    }
    return Unit
}

/** The vars in ref paths that are not bound yet. When the evaluator evaluates the ref, it enumerates these vars. */
internal fun Safety.refOutputs(t: Term, bound: Set<String>): Set<String> {
    val out = mutableSetOf<String>()
    fun walk(t: Term) {
        when (t) {
            is Ref -> {
                walk(t.head)
                t.path.forEach { p ->
                    when (p) {
                        is Var -> if (p.name !in bound) out += p.name
                        is ArrayTerm, is ObjectTerm -> unifyOutputs(p, bound, out)
                        else -> walk(p)
                    }
                }
            }
            is ArrayTerm -> t.items.forEach(::walk)
            is SetTerm -> t.items.forEach(::walk)
            is ObjectTerm -> t.entries.forEach { walk(it.first); walk(it.second) }
            is Call -> t.args.forEach(::walk)
            else -> {}
        }
    }
    walk(t)
    return out
}
