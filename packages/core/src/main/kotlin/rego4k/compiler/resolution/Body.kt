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
import rego4k.ast.terms.Call
import rego4k.ast.terms.Ref
import rego4k.ast.terms.Var
import rego4k.ast.traversals.collectVars
import rego4k.parser.body
import rego4k.parser.withs

// The resolution of bodies and expressions.

internal fun Resolver.resolveQuery(body: Body): Body = order(resolveBody(body, Scope(null)), emptySet())

/** Resolves [body] in [scope]. The vars that the body uses, and that nothing declares, become locals of [scope]. */
internal fun Resolver.resolveBody(body: Body, scope: Scope): Body {
    // Register the vars that this body uses directly before the closures, so that nested closures share them.
    val direct = linkedSetOf<String>()
    val declared = mutableSetOf<String>()
    body.forEach { e ->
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
    return body.flatMap { expandNot(resolveExpr(it, scope)) }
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
            SomeIn(k.key?.let { declare(it, scope) }, declare(k.value, scope), coll)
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
            Every(key, value, domain, reorderNested(body, bound))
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

/** The target of `with`. A global name becomes its ref; `input...` and `data...` stay as they are. */
private fun Resolver.resolveWithTarget(target: Ref): Ref {
    val head = target.headVar ?: return target
    if (head.name == "input" || head.name == "data") return target
    globals[head.name]?.let { return Ref(it.head, it.path + target.path) }
    return target
}

/** A block or logic operand. It has its own scope. The evaluator evaluates it when its outer vars are bound. */
private fun Resolver.resolveGroup(body: Body, scope: Scope): Body = reorderNested(resolveBody(body, Scope(scope)), scope.allNames())

/**
 * Reorders a nested body (a closure, an `every` body, a group) on the assumption that [outerBound] are bound.
 * The evaluator examines the safety of nested bodies again at eval time, so an unsafe order is not an error here.
 */
internal fun Resolver.reorderNested(body: Body, outerBound: Set<String>): Body = order(body, outerBound, strict = false)

/**
 * Orders [body] for safety (see [rego4k.compiler.safety.Safety.reorder]). Then adds the expressions that OPA evaluates
 * before each `not` ([hoistNotRefs]). OPA adds them after its safety check too.
 */
internal fun Resolver.order(body: Body, bound: Set<String>, strict: Boolean = true): Body =
    safety.reorder(body, bound, strict).flatMap { hoistNotRefs(it) }
