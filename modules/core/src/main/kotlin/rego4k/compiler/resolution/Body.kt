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
import rego4k.ast.terms.Term
import rego4k.ast.terms.Scalar
import rego4k.ast.terms.SetCompr
import rego4k.ast.terms.refToName
import rego4k.values.Str
import rego4k.ast.terms.Var
import rego4k.ast.traversals.collectVars
import rego4k.compiler.isPrintCall
import rego4k.trampolines.Trampoline
import rego4k.trampolines.checkpoint
import rego4k.parser.body
import rego4k.parser.withs
import rego4k.optins.Rego4kVolatile

// The resolution of bodies and expressions.

@Rego4kVolatile fun Resolver.resolveQuery(body: Body): Body = order(Trampoline.run { resolveBody(body, Scope(null)) }, { false })

/** Resolves [body] in [scope]. The vars that the body uses, and that nothing declares, become locals of [scope]. */
@Rego4kVolatile suspend fun Resolver.resolveBody(body: Body, scope: Scope): Body {
    val exprs = body.flatMap { replaceMetadata(it) }.map { printArgsInClosures(it) }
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
        .forEach { scope.declare(it, if (scope.parent != null) "$it\$${names.next()}" else it) }
    return exprs.flatMap { moveWithValues(resolveExpr(it, scope), scope) }.flatMap { expandNot(it) }.flatMap { moveEveryDomain(it) }
        .flatMap { moveNestedCalls(it) }
}

@Rego4kVolatile suspend fun Resolver.resolveExpr(e: Expr, scope: Scope): Expr {
    checkpoint()
    val withs = e.with.map { With(resolveWithTarget(it.target), resolveTerm(it.value, scope)) }
    val kind = when (val k = e.kind) {
        is SomeDecl -> SomeDecl(k.vars.map { declare(it, scope) as Var })
        is Not -> Not(resolveExpr(k.expr, scope))
        is Block -> Block(resolveGroup(k.body, scope))
        is Logic -> {
            // An operand with nested calls becomes more than one expression (see [moveNestedCalls]). Then it is a block.
            suspend fun operand(op: Expr) = resolveGroup(listOf(op), scope).let { if (it.size == 1) it.single() else Expr(Block(it), location = op.location, generated = true) }
            val left = operand(k.left)
            val right = operand(k.right)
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
            Every(key, value, domain, order(body, { it in bound || scope.hasLocal(it) }))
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
 * an expression of its own before the replacement (see [MovedTerms.moveCalls]).
 *
 * ```rego
 * rego.metadata.rule() with input as count(x)     # $term0 = count(x); {}
 * ```
 */
private fun Resolver.replaceMetadata(e: Expr): Body {
    val replaced = metadata?.replace(e) ?: return listOf(e)
    val moved = MovedTerms(names, e.location)
    e.with.forEach { moved.moveCalls(it.value) }
    return moved.body + replaced
}

/**
 * Puts each argument of a call of `print` in a set comprehension, as OPA does (`rewritePrintCalls`). Thus an undefined
 * argument does not stop the body, and the vars of an argument are local to it. The calls of an argument move into the
 * body of its comprehension (see [moveNestedCalls]). As in OPA, the call loses its `with` modifiers (see [isPrintCall]).
 *
 * ```rego
 * print(x + 1) with input as 1     # print({$local0 | $local0 = x + 1})
 * ```
 */
private fun Resolver.printArgsInClosures(e: Expr): Expr {
    if (!e.isPrintCall) return e
    val call = (e.kind as TermExpr).term as Call
    val args = call.args.map { arg ->
        val v = newVar()
        val at = arg.location ?: e.location
        SetCompr(v, listOf(Expr(TermExpr(Call(Ref(Var("eq"), emptyList()), listOf(v, arg), call.location)), location = at)), at)
    }
    return Expr(TermExpr(call.copy(args = args)), location = e.location)
}

/**
 * Moves each `with` value of [e] that needs an evaluation into an expression before [e], as OPA does. A value that
 * replaces a function stays. See [MovedTerms]. As in OPA, these steps occur in this order:
 * 1. The calls of all the values move (`expandExpr`, see [MovedTerms.moveCalls]).
 * 2. Each value that still needs an evaluation moves (`rewriteWithModifiers`).
 *
 * OPA does step 2 in each body of a rule, but only in the top-level body of a query. In a nested body of a query
 * ([scope] has a parent), only the calls of a value move. The evaluator evaluates the other parts of the value only
 * when a ref reads the target (see [rego4k.evaluator.applyWiths]).
 *
 * ```rego
 * x with input.a as data.r with input.b as count(y)    # $term0 = count(y); $term1 = data.r; x with input.a as $term1 with input.b as $term0
 * ```
 */
private fun Resolver.moveWithValues(e: Expr, scope: Scope): Body {
    val moved = MovedTerms(names, e.location)
    val lazy = pkg == null && scope.parent != null
    fun List<With>.moveValues(move: (Term) -> Term) = map { w -> if (replacesFunction(w.target)) w else w.copy(value = move(w.value)) }
    val calls = e.with.moveValues(moved::moveCalls)
    val with = if (lazy) calls else calls.moveValues(moved::moveIfEvaluated)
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
private suspend fun Resolver.resolveGroup(body: Body, scope: Scope): Body = order(resolveBody(body, Scope(scope)), scope::hasLocal)

/**
 * Orders [body] for safety (see [rego4k.compiler.safety.Safety.reorder]), with the vars for which [isBound] is true
 * bound at the start. For a nested body (a closure, an `every` body, a group), these are the vars of the scopes around it.
 * The vars of the [head] terms must be bound after the body. Then adds the expressions that OPA evaluates
 * before each `not` ([hoistNotRefs]). OPA adds them after its safety check too.
 */
@Rego4kVolatile fun Resolver.order(body: Body, isBound: (String) -> Boolean, head: List<Term> = emptyList()): Body =
    safety.reorder(body, isBound, head).map { rewriteEquals(it) }.flatMap { hoistNotRefs(it) }

/**
 * In a module, OPA changes an expression `a == b`, also in a `not`, to `a = b` after its safety check (`rewriteEquals`).
 * Then it moves the refs of a composite operand of `=` into expressions of their own, but a ref operand stays. Thus
 * OPA evaluates the refs of a composite operand first (see [rego4k.evaluator.unifyOperands]). A query keeps
 * `==`, unless it is for a partial evaluation (see [Resolver.equalsAsUnification]).
 *
 * ```rego
 * q if { data.p.a == [data.p.b] }   # in a module: data.p.b first, then data.p.a
 * ```
 */
private fun Resolver.rewriteEquals(e: Expr): Expr {
    if (!equalsAsUnification) return e
    return when (val k = e.kind) {
        is TermExpr -> {
            val t = k.term
            if (t is Call && t.opName == "equal" && t.args.size == 2) e.copy(kind = TermExpr(t.copy(op = Ref(Var("eq"), emptyList(), t.op.location))))
            else e
        }
        is Not -> e.copy(kind = Not(rewriteEquals(k.expr)))
        else -> e
    }
}
