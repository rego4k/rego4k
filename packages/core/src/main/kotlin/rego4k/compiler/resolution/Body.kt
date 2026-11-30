package rego4k.compiler.resolution

import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.With
import rego4k.ast.exprkinds.Block
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.Logic
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.SomeDecl
import rego4k.ast.exprkinds.SomeIn
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.ArrayTerm
import rego4k.ast.terms.Call
import rego4k.ast.terms.ObjectTerm
import rego4k.ast.terms.SetTerm
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Term
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.refToName
import rego4k.values.Str
import rego4k.ast.terms.Var
import rego4k.ast.traversals.collectVars
import rego4k.parser.body
import rego4k.parser.withs

// The resolution of bodies and expressions.

internal fun Resolver.resolveQuery(body: Body): Body = order(resolveBody(body, Scope(null)), emptySet())

/** Resolves [body] in [scope]. The vars that the body uses, and that nothing declares, become locals of [scope]. */
internal fun Resolver.resolveBody(body: Body, scope: Scope): Body {
    val exprs = body.flatMap { replaceMetadata(it) }
    // Register the vars that this body uses directly before the closures, so that nested closures share them.
    val direct = linkedSetOf<String>()
    val declared = mutableSetOf<String>()
    exprs.forEach { e ->
        when (val k = e.kind) {
            is SomeDecl -> k.vars.forEach { declared += it.name }
            is SomeIn -> { k.key?.let { collectVars(it, declared, false) }; collectVars(k.value, declared, false) }
            is TermExpr -> {
                val t = k.term
                if (t is Call && t.opName == "assign") collectVars(t.args[0], declared, false)
            }
            else -> {}
        }
        collectVars(e, direct, deep = false, declarations = false)
    }
    direct.removeAll(declared)
    direct.filter { it !in globals && scope.lookup(it) == null && !it.startsWith("$") && it != "input" && it != "data" }
        .forEach { scope.names[it] = if (scope.parent != null) "$it\$${names.next()}" else it }
    return exprs.flatMap { moveWithValues(resolveExpr(it, scope)) }.flatMap { expandNot(it) }.flatMap { moveEveryDomain(it) }
}

internal fun Resolver.resolveExpr(e: Expr, scope: Scope): Expr {
    val withs = e.with.map { With(resolveWithTarget(it.target), resolveTerm(it.value, scope)) }
    val kind = when (val k = e.kind) {
        is SomeDecl -> SomeDecl(k.vars.map { declare(it, scope) as Var })
        is Not -> Not(resolveExpr(k.expr, scope))
        is Block -> Block(resolveGroup(k.body, scope))
        is Logic -> {
            val left = resolveGroup(listOf(k.left), scope).single()
            val right = resolveGroup(listOf(k.right), scope).single()
            when (k) { is Logic.And -> Logic.And(left, right); is Logic.Or -> Logic.Or(left, right) }
        }
        is SomeIn -> {
            val coll = resolveTerm(k.collection, scope)
            val declared = declare(listOfNotNull(k.key, k.value), scope)
            SomeIn(declared.first().takeIf { k.key != null }, declared.last(), coll)
        }
        is Every -> {
            val domain = resolveTerm(k.domain, scope)
            val everyScope = Scope(scope)
            val key = k.key?.let { declare(it, everyScope) }
            val value = declare(k.value, everyScope)
            val body = resolveBody(k.body, Scope(everyScope))
            val bound = mutableSetOf<String>()
            key?.let { collectVars(it, bound, false) }
            collectVars(value, bound, false)
            Every(key, value, domain, order(body, bound + scope.allNames()))
        }
        is TermExpr -> {
            val t = k.term
            if (t is Call && t.opName == "assign") {
                val rhs = resolveTerm(t.args[1], scope)
                val lhs = declare(t.args[0], scope)
                TermExpr(Call(t.op, listOf(lhs, rhs), t.location))
            } else TermExpr(resolveTerm(t, scope))
        }
    }
    return e.copy(kind = kind, with = withs)
}

/**
 * If [e] is a call of `rego.metadata.*`, returns its replacement (see [rego4k.compiler.RuleMetadata.replace]).
 * The replacement has no `with` modifiers. But as in OPA, each call in a `with` value of [e] stays: it moves into
 * an expression of its own before the replacement.
 *
 * ```rego
 * rego.metadata.rule() with input as count(x)     # $term0 = count(x); {}
 * ```
 */
private fun Resolver.replaceMetadata(e: Expr): Body {
    val replaced = metadata?.replace(e) ?: return listOf(e)
    val moved = MovedTerms(names, e.location)
    e.with.forEach { w -> outerCalls(w.value).forEach { moved.move(it) } }
    return moved.body + replaced
}

/** The calls in [t] that are not in other calls or in closures. */
private fun outerCalls(t: Term): List<Call> = when (t) {
    is Call -> listOf(t)
    is Ref -> outerCalls(t.head) + t.path.flatMap(::outerCalls)
    is ArrayTerm -> t.items.flatMap(::outerCalls)
    is SetTerm -> t.items.flatMap(::outerCalls)
    is ObjectTerm -> t.entries.flatMap { outerCalls(it.first) + outerCalls(it.second) }
    else -> emptyList()
}

/**
 * Moves each `with` value of [e] that needs an evaluation into an expression before [e], as OPA does
 * (`rewriteWithModifiers`). A value that replaces a function stays. See [MovedTerms].
 */
private fun Resolver.moveWithValues(e: Expr): Body {
    val moved = MovedTerms(names, e.location)
    val with = e.with.map { w -> if (replacesFunction(w.target)) w else w.copy(value = moved.moveIfEvaluated(w.value)) }
    return moved.body + e.copy(with = with)
}

/** True if the `with` [target] is a builtin or a user function. */
private fun Resolver.replacesFunction(target: Ref): Boolean =
    target.headVar != null && target.path.all { it is Scalar && it.value is Str } && arity(refToName(target)) != null

/**
 * If [e] is `every`, returns an expression that binds its domain to a new var, then [e] with that var as its domain.
 * OPA does the same (`expandExpr`). Thus a ref in the domain can bind vars, and `every` runs for each value of the domain.
 *
 * ```rego
 * every y in data.d[x] { y > 2 }      # $domain0 = data.d[x]; every y in $domain0 { y > 2 }
 * ```
 */
private fun Resolver.moveEveryDomain(e: Expr): Body {
    val every = e.kind as? Every ?: return listOf(e)
    val domain = Var("\$domain${names.next()}")
    val bind = Expr(TermExpr(Call(Ref(Var("eq"), emptyList()), listOf(domain, every.domain), e.location)), e.with, e.location)
    return listOf(bind, e.copy(kind = every.copy(domain = domain)))
}

/** The target of `with`. A global name becomes its ref; `input...` and `data...` stay as they are. */
private fun Resolver.resolveWithTarget(target: Ref): Ref {
    val head = target.headVar ?: return target
    if (head.name == "input" || head.name == "data") return target
    globals[head.name]?.let { return Ref(it.head, it.path + target.path) }
    return target
}

/** A block or logic operand. It has its own scope. The evaluator evaluates it when its outer vars are bound. */
private fun Resolver.resolveGroup(body: Body, scope: Scope): Body = order(resolveBody(body, Scope(scope)), scope.allNames())

/**
 * Orders [body] for safety (see [rego4k.compiler.safety.Safety.reorder]), with the vars [bound] at the start.
 * For a nested body (a closure, an `every` body, a group), [bound] holds the vars of the scopes around it.
 * The vars of the [head] terms must be bound after the body. Then adds the expressions that OPA evaluates
 * before each `not` ([hoistNotRefs]). OPA adds them after its safety check too.
 */
internal fun Resolver.order(body: Body, bound: Set<String>, head: List<Term> = emptyList()): Body =
    safety.reorder(body, bound, head).flatMap { hoistNotRefs(it) }
