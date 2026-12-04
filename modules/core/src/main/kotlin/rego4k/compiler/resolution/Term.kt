package rego4k.compiler.resolution

import rego4k.errors.RegoException
import rego4k.ast.Expr
import rego4k.ast.With
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.*
import rego4k.compiler.uniqueKeys
import rego4k.trampolines.checkpoint
import rego4k.values.Str
import rego4k.parser.body
import rego4k.optins.Rego4kVolatile

// The resolution of terms: vars, refs, calls and comprehensions.

/**
 * Resolves [t] in [scope]. The function does a checkpoint of the trampoline, so a deep term, for example a chain of 10000
 * operators or 10000 nested comprehensions, does not overflow the stack.
 */
@Rego4kVolatile suspend fun Resolver.resolveTerm(t: Term, scope: Scope): Term {
    checkpoint()
    return when (t) {
        is Scalar -> t
        is Var -> resolveVar(t, scope)
        is Ref -> {
            val head = when (val h = t.head) {
                is Var -> resolveVar(h, scope)
                else -> resolveTerm(h, scope)
            }
            val path = t.path.map { resolveTerm(it, scope) }
            if (head is Ref) Ref(head.head, head.path + path, t.location) else Ref(head, path, t.location)
        }
        is ArrayTerm -> ArrayTerm(t.items.map { resolveTerm(it, scope) }, t.location)
        is SetTerm -> SetTerm(t.items.map { resolveTerm(it, scope) }, t.location)
        is ObjectTerm -> ObjectTerm(uniqueKeys(t.entries) { resolveTerm(it, scope) }.map { (k, v) -> resolveTerm(k, scope) to resolveTerm(v, scope) }, t.location)
        // As in OPA, the calls of the head move first (`rewriteExprTerms`), then the terms that need an evaluation (`rewriteComprehensionTerms`).
        is ArrayCompr -> MovedTerms(names, t.location).let { moved ->
            val head = moved.moveIfEvaluated(moved.moveCalls(t.head))
            comprehension(scope) { s -> val b = resolveBody(t.body + moved.body, s); ArrayCompr(resolveTerm(head, s), b, t.location) }
        }
        is SetCompr -> MovedTerms(names, t.location).let { moved ->
            val head = moved.moveIfEvaluated(moved.moveCalls(t.head))
            comprehension(scope) { s -> val b = resolveBody(t.body + moved.body, s); SetCompr(resolveTerm(head, s), b, t.location) }
        }
        is ObjectCompr -> MovedTerms(names, t.location).let { moved ->
            val keyCalls = moved.moveCalls(t.key)
            val valueCalls = moved.moveCalls(t.value)
            val key = moved.moveIfEvaluated(keyCalls)
            val value = moved.moveIfEvaluated(valueCalls)
            comprehension(scope) { s -> val b = resolveBody(t.body + moved.body, s); ObjectCompr(resolveTerm(key, s), resolveTerm(value, s), b, t.location) }
        }
        is Call -> metadata?.replace(t)?.let { resolveTerm(it, scope) }
            ?: Call(resolveOperator(t.op, t), t.args.map { resolveTerm(it, scope) }, t.location)
        is TemplateString -> TemplateString(t.parts.map {
            when (it) {
                is Term -> resolveTerm(placeholder(it, emptyList(), scope), scope)
                is Expr -> resolveTerm(placeholder((it.kind as TermExpr).term, it.with, scope), scope)
                else -> it
            }
        })
    }
}

/**
 * A placeholder [t] of a template string, as OPA makes it (`rewriteTemplateString`). [scope] tells if a var of [t]
 * is local, and the caller resolves the result:
 * - A scalar or a local var stays as it is.
 * - A ref to rules that always give a value (see [Resolver.definedRules]) becomes the set of the ref. As in OPA, the
 *   `with` modifiers of the placeholder go away. The evaluator continues at the first value of the rules, so the
 *   errors of the continuation come before a conflict of the rules.
 * - Each other term becomes a closure: the set of the values of [t], with the `with` modifiers of the placeholder. The
 *   calls of [t] move into the body of the closure (see [moveNestedCalls]). Thus a deep chain of operators in a
 *   placeholder does not overflow the stack.
 *
 * ```rego
 * $"a{x + 1}"          # $"a{{$local0 | $local0 = x + 1}}"
 * $"a{data.p.r}"       # $"a{{data.p.r}}" if data.p.r has a default rule
 * ```
 */
private suspend fun Resolver.placeholder(t: Term, with: List<With>, scope: Scope): Term {
    val resolved = when (t) {
        is Scalar -> return t
        is Var -> resolveVar(t, scope)
        // A ref to rules has only scalars in its path. Resolve only such a ref here: a closure in a path needs the scope of the closure.
        is Ref -> if (t.path.all { it is Scalar }) resolveTerm(t, scope) else null
        else -> null
    }
    if (resolved is Var && resolved.name != "input" && resolved.name != "data") return t
    if (resolved is Ref && resolved.headVar?.name == "data" && definedRules(dataPath(resolved))) return SetTerm(listOf(t))
    return newVar().let { v -> SetCompr(v, listOf(Expr(TermExpr(Call(Ref(Var("eq"), emptyList()), listOf(v, t), t.location)), with, t.location)), t.location) }
}

/** The path in the data document of the ref [ref] with only strings in its path, or an empty path if it has other terms. */
private fun dataPath(ref: Ref): List<String> = ref.path.map { ((it as Scalar).value as? Str)?.value ?: return emptyList() }

/** A local becomes its unique name, and a global becomes its ref. Other vars stay as they are. */
private fun Resolver.resolveVar(v: Var, scope: Scope): Term {
    if (v.isWildcard) return v
    scope.lookup(v.name)?.let { return Var(it) }
    globals[v.name]?.let { return it }
    return v
}

/** Resolves a comprehension in a new scope. Its body is reordered with the vars of the outer scopes bound. */
private inline fun <T : Term> Resolver.comprehension(scope: Scope, resolve: (Scope) -> T): Term {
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
