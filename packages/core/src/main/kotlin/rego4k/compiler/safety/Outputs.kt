package rego4k.compiler.safety

import rego4k.ast.terms.*
import rego4k.ast.traversals.cyclicParts
import rego4k.ast.traversals.refPathVars
import rego4k.ast.traversals.or
import rego4k.ast.traversals.walk

// The vars that a term binds when the evaluator evaluates it.
// The functions get the bound vars as a function [isBound], not as a set. Thus a function can add the vars that it
// binds without a copy of the set, and the cost of an expression does not grow with the number of vars of the body.

/**
 * The vars that the term expression [t] binds: by unification (`x = y`, `x := y`), as the output argument
 * of a call (`count(xs, n)`), or as unbound vars in ref paths (`xs[i]`). Null if [t] cannot be evaluated yet.
 */
internal fun Safety.termOutputs(t: Term, isBound: (String) -> Boolean): Set<String>? {
    if (t is Call) {
        val name = refToName(t.op)
        if (name == "eq" || name == "assign") {
            val out = mutableSetOf<String>()
            return if (unifySafe(t.args[0], t.args[1], isBound, out)) out else null
        }
        val n = arity(name)
        if (n != null && t.args.size == n + 1) {
            val inputs = t.args.dropLast(1)
            if (!evaluableAll(inputs, isBound)) return null
            val refs = inputs.flatMapTo(mutableSetOf()) { refOutputs(it, isBound) }
            val out = mutableSetOf<String>()
            unifyOutputs(t.args.last(), isBound.or { it in refs }, out) ?: return null
            return refs + out
        }
    }
    if (!evaluable(t, isBound)) return null
    return refOutputs(t, isBound)
}

/**
 * Unifies [a] and [b], and adds the vars that this binds to [out]. This succeeds if at least one side is evaluable
 * and the other side is a pattern. Arrays and objects can also unify element by element, in any safe order.
 * A var also unifies with an array or object that refers to the var only in object keys (see [cyclicParts]).
 */
private fun Safety.unifySafe(a: Term, b: Term, isBound: (String) -> Boolean, out: MutableSet<String>): Boolean {
    val cur = isBound.or { it in out }
    if (evaluable(a, cur)) {
        val refsOfA = refOutputs(a, cur)
        val afterA = cur.or { it in refsOfA }
        if (evaluable(b, afterA)) { out += refsOfA; out += refOutputs(b, afterA); return true }
        val o = mutableSetOf<String>()
        if (unifyOutputs(b, afterA, o) != null) { out += refsOfA; out += o; return true }
    }
    if (evaluable(b, cur)) {
        val refsOfB = refOutputs(b, cur)
        val o = mutableSetOf<String>()
        if (unifyOutputs(a, cur.or { it in refsOfB }, o) != null) { out += refsOfB; out += o; return true }
    }
    if (a is ArrayTerm && b is ArrayTerm && a.items.size == b.items.size) {
        val pending = a.items.zip(b.items).toMutableList()
        while (pending.isNotEmpty()) {
            val i = pending.indexOfFirst { (x, y) -> unifySafe(x, y, cur, mutableSetOf()) }
            if (i < 0) return false
            val (x, y) = pending.removeAt(i)
            unifySafe(x, y, cur, out)
        }
        return true
    }
    if (a is ObjectTerm && b is ObjectTerm && a.entries.size == b.entries.size) {
        val bm = b.entries.toMap()
        val pairs = a.entries.map { (k, v) -> v to (bm[k] ?: return false) }
        return unifySafe(ArrayTerm(pairs.map { it.first }), ArrayTerm(pairs.map { it.second }), cur, out)
    }
    for ((v, t) in listOf(a to b, b to a)) {
        val parts = (v as? Var)?.takeIf { !cur(it.name) }?.let { cyclicParts(it.name, t) } ?: continue
        if (evaluableAll(parts, cur)) {
            val refs = parts.flatMap { refOutputs(it, cur) }
            out += v.name
            out += refs
            return true
        }
    }
    return false
}

/** If [t] can bind as a pattern against a value, adds the vars that it binds to [out]. If not, returns null. */
internal fun Safety.unifyOutputs(t: Term, isBound: (String) -> Boolean, out: MutableSet<String>): Unit? {
    walk(t) { part ->
        when (part) {
            is Var -> { if (!isBound(part.name)) out += part.name; emptyList() }
            is Scalar -> emptyList()
            is ArrayTerm -> part.items
            is ObjectTerm -> if (part.entries.all { evaluable(it.first, isBound) }) part.entries.map { it.second } else return null
            else -> {
                val cur = isBound.or { it in out }
                if (!evaluable(part, cur)) return null
                out += refOutputs(part, cur)
                emptyList()
            }
        }
    }
    return Unit
}

/** The vars in ref paths that are not bound yet. When the evaluator evaluates the ref, it enumerates these vars. */
internal fun refOutputs(t: Term, isBound: (String) -> Boolean): Set<String> = refPathVars(t).filterNotTo(mutableSetOf(), isBound)
