package rego4k.compiler.resolution

import rego4k.errors.RegoException
import rego4k.ast.Expr
import rego4k.ast.With
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.*
import rego4k.compiler.uniqueKeys
import rego4k.parser.body

// The resolution of terms: vars, refs, calls and comprehensions.

/** Resolves [term] in [scope]. The function is deep-recursive, so a deep term, for example a chain of 10000 operators, does not overflow the stack. */
internal fun Resolver.resolveTerm(term: Term, scope: Scope): Term = DeepRecursiveFunction<Term, Term> { t ->
    when (t) {
        is Scalar -> t
        is Var -> resolveVar(t, scope)
        is Ref -> {
            val head = when (val h = t.head) {
                is Var -> resolveVar(h, scope)
                else -> callRecursive(h)
            }
            val path = t.path.map { callRecursive(it) }
            if (head is Ref) Ref(head.head, head.path + path) else Ref(head, path)
        }
        is ArrayTerm -> ArrayTerm(t.items.map { callRecursive(it) })
        is SetTerm -> SetTerm(t.items.map { callRecursive(it) })
        is ObjectTerm -> ObjectTerm(uniqueKeys(t.entries) { resolveTerm(it, scope) }.map { (k, v) -> callRecursive(k) to callRecursive(v) })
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
        is Call -> metadata?.replace(t)?.let { callRecursive(it) }
            ?: Call(resolveOperator(t.op, t), t.args.map { callRecursive(it) }, t.location)
        is TemplateString -> TemplateString(t.parts.map {
            when (it) {
                is Var, is Scalar -> callRecursive(it)
                is Term -> callRecursive(placeholder(it, emptyList()))
                is Expr -> callRecursive(placeholder((it.kind as TermExpr).term, it.with))
                else -> it
            }
        })
    }
}(term)

/**
 * The closure of a placeholder of a template string, as OPA makes it (`rewriteTemplateStrings`): the set of the values
 * of [t], with the `with` modifiers of the placeholder. A var or a scalar stays as it is. The calls of [t] move into the
 * body of the closure (see [moveNestedCalls]). Thus a deep chain of operators in a placeholder does not overflow the stack.
 *
 * ```rego
 * $"a{x + 1}"      # $"a{{$local0 | $local0 = x + 1}}"
 * ```
 */
private fun Resolver.placeholder(t: Term, with: List<With>): SetCompr = newVar().let { v ->
    SetCompr(v, listOf(Expr(TermExpr(Call(Ref(Var("eq"), emptyList()), listOf(v, t), null)), with)))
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
    return when (t) {
        is ArrayCompr -> t.copy(body = order(t.body, scope::hasLocal, listOf(t.head)))
        is SetCompr -> t.copy(body = order(t.body, scope::hasLocal, listOf(t.head)))
        is ObjectCompr -> t.copy(body = order(t.body, scope::hasLocal, listOf(t.key, t.value)))
        else -> t
    }
}

/** The function that [call] calls: a user function (by its full ref) or a builtin. Throws a type error if there is none. */
private fun Resolver.resolveOperator(op: Ref, call: Call): Ref {
    val resolved = op.headVar?.let { globals[it.name] }?.let { Ref(it.head, it.path + op.path) } ?: op
    val name = refToName(resolved)
    if (name == "eq" || name == "assign" || arity(name) != null) return resolved
    throw RegoException(RegoException.TYPE, "undefined function ${resolved.text()}", call.location)
}
