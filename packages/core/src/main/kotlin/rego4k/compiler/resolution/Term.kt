package rego4k.compiler.resolution

import rego4k.errors.RegoException
import rego4k.ast.Expr
import rego4k.ast.terms.*
import rego4k.parser.body

// The resolution of terms: vars, refs, calls and comprehensions.

internal fun Resolver.resolveTerm(t: Term, scope: Scope): Term = when (t) {
    is Scalar -> t
    is Var -> resolveVar(t, scope)
    is Ref -> {
        val head = when (val h = t.head) {
            is Var -> resolveVar(h, scope)
            else -> resolveTerm(h, scope)
        }
        val path = t.path.map { resolveTerm(it, scope) }
        if (head is Ref) Ref(head.head, head.path + path) else Ref(head, path)
    }
    is ArrayTerm -> ArrayTerm(t.items.map { resolveTerm(it, scope) })
    is SetTerm -> SetTerm(t.items.map { resolveTerm(it, scope) })
    is ObjectTerm -> ObjectTerm(t.entries.map { (k, v) -> resolveTerm(k, scope) to resolveTerm(v, scope) })
    is ArrayCompr -> MovedTerms(names, null).let { moved ->
        val head = moved.moveIfEvaluated(t.head)
        comprehension(scope) { s -> val b = resolveBody(t.body + moved.body, s); ArrayCompr(resolveTerm(head, s), b) }
    }
    is SetCompr -> MovedTerms(names, null).let { moved ->
        val head = moved.moveIfEvaluated(t.head)
        comprehension(scope) { s -> val b = resolveBody(t.body + moved.body, s); SetCompr(resolveTerm(head, s), b) }
    }
    is ObjectCompr -> MovedTerms(names, null).let { moved ->
        val key = moved.moveIfEvaluated(t.key)
        val value = moved.moveIfEvaluated(t.value)
        comprehension(scope) { s -> val b = resolveBody(t.body + moved.body, s); ObjectCompr(resolveTerm(key, s), resolveTerm(value, s), b) }
    }
    is Call -> when {
        metadata != null && t.args.isEmpty() && t.opName == "rego.metadata.chain" -> Scalar(metadata.chain)
        metadata != null && t.args.isEmpty() && t.opName == "rego.metadata.rule" -> Scalar(metadata.rule)
        else -> Call(resolveOperator(t.op, t), t.args.map { resolveTerm(it, scope) }, t.location)
    }
    is TemplateString -> TemplateString(t.parts.map {
        when (it) {
            is Term -> resolveTerm(it, scope)
            is Expr -> resolveExpr(it, scope)
            else -> it
        }
    })
}

/** A local becomes its unique name, and a global becomes its ref. Other vars stay as they are. */
private fun Resolver.resolveVar(v: Var, scope: Scope): Term {
    if (v.isWildcard) return v
    scope.lookup(v.name)?.let { return Var(it) }
    globals[v.name]?.let { return it }
    return v
}

/** Resolves a comprehension in a new scope. Its body is reordered with the vars of the outer scopes bound. */
private fun <T : Term> Resolver.comprehension(scope: Scope, resolve: (Scope) -> T): Term {
    val t = resolve(Scope(scope))
    val outerBound = scope.allNames()
    return when (t) {
        is ArrayCompr -> t.copy(body = order(t.body, outerBound, listOf(t.head)))
        is SetCompr -> t.copy(body = order(t.body, outerBound, listOf(t.head)))
        is ObjectCompr -> t.copy(body = order(t.body, outerBound, listOf(t.key, t.value)))
        else -> t
    }
}

/** The function that [call] calls: a user function (by its full ref) or a builtin. Throws a type error if there is none. */
private fun Resolver.resolveOperator(op: Ref, call: Call): Ref {
    val head = op.headVar!!.name
    if (head == "data") return op
    globals[head]?.let { return Ref(it.head, it.path + op.path) }
    val name = refToName(op)
    if (name == "eq" || name == "assign" || arity(name) != null) return op
    throw RegoException(RegoException.TYPE, "undefined function $name", call.location)
}
