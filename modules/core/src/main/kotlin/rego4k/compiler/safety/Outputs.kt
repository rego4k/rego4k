package rego4k.compiler.safety

import rego4k.ast.terms.*
import rego4k.ast.traversals.refPathVars
import rego4k.ast.traversals.or
import rego4k.ast.traversals.walk
import rego4k.optins.Rego4kVolatile

// The vars that a term binds when the evaluator evaluates it.
// The functions get the bound vars as a function [isBound], not as a set. Thus a function can add the vars that it
// binds without a copy of the set, and the cost of an expression does not grow with the number of vars of the body.

/**
 * The vars that the term expression [t] binds: by unification (`x = y`, `x := y`), as the output argument
 * of a call (`count(xs, n)`), or as unbound vars in ref paths (`xs[i]`). Null if [t] cannot be evaluated yet.
 */
@Rego4kVolatile fun Safety.termOutputs(t: Term, isBound: (String) -> Boolean): Set<String>? {
    if (t is Call) {
        val name = refToName(t.op)
        if (name == "eq" || name == "assign") return Unification(this, isBound).unify(t.args[0], t.args[1])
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

/** If [t] can bind as a pattern against a value, adds the vars that it binds to [out]. If not, returns null. */
@Rego4kVolatile fun Safety.unifyOutputs(t: Term, isBound: (String) -> Boolean, out: MutableSet<String>): Unit? {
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
@Rego4kVolatile fun refOutputs(t: Term, isBound: (String) -> Boolean): Set<String> = refPathVars(t).filterNotTo(mutableSetOf(), isBound)
