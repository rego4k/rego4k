package rego4k.compiler.checks.safevars

import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.Rule
import rego4k.ast.exprkinds.Block
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.Logic
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.SomeDecl
import rego4k.ast.exprkinds.SomeIn
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.*
import rego4k.trampolines.Trampoline
import rego4k.trampolines.checkpoint
import rego4k.compiler.TEMPLATE_STRING
import rego4k.errors.RegoException
import rego4k.ast.traversals.or
import rego4k.optins.Rego4kVolatile
import rego4k.compiler.checks.safevars.vars.safetyVars
import rego4k.compiler.checks.safevars.vars.allVars

/**
 * OPA's check of the parts of template strings (`rewriteTemplateStrings`). A part that is not a var becomes a closure.
 * Each var of such a part must be bound by an expression of its body, in any order, or be a parameter of the function.
 * Else the error is "var x is undeclared". A part that is a var has the safety check of the body instead.
 *
 * The check examines a rule or a query after [Expansion], which makes the call of each template string, as OPA does.
 * OPA examines the template strings before it moves nested calls into expressions of their own, so [Bindings] gives the
 * vars that the body binds.
 * A comprehension and the body of `every` have their own bound vars (see [closure]). [arity] gives the number of args of a function by
 * its full name, or null for an unknown function. [generative] holds the names of the builtins that give any number of
 * results (relations in OPA). A part cannot call such a builtin.
 *
 * ```rego
 * r if { x := $"{y + 1}" }      # var y is undeclared
 * r if { x := $"{y + 1}"; y := 1 }   # no error: y is bound in the body
 * r if { x := $"{walk(y)}" }    # illegal call to relation built-in 'walk' that may cause multiple outputs
 * ```
 */
@Rego4kVolatile class TemplateStrings(private val arity: (String) -> Int?, private val moves: Moves, private val generative: Set<String>) {

    /** The errors of an expanded branch of a rule: the vars of its parameters are bound. */
    fun check(rule: Rule.Defined): List<RegoException> =
        Trampoline.run { check(rule.body, emptyList(), (UnsafeVars.RESERVED + mutableSetOf<String>().also { s -> rule.head.args?.forEach { allVars(it, s) } })::contains) }

    /** The errors of an expanded query. */
    fun check(query: Body): List<RegoException> = Trampoline.run { check(query, emptyList(), UnsafeVars.RESERVED::contains) }

    /** The errors of [body], and of [heads] (the head of a comprehension), where the vars for which [isGlobal] is true are bound. */
    private suspend fun check(body: Body, heads: List<Term>, isGlobal: (String) -> Boolean): List<RegoException> {
        val bindings = Bindings(isGlobal, arity, moves)
        body.forEach(bindings::add)
        val safe = bindings.isBound
        return body.flatMap { expr(it, safe) } + heads.flatMap { term(it, safe) }
    }

    /** The errors of [e]. The function does a checkpoint of the trampoline, so a deep chain of `and` or `or` does not overflow the stack. */
    private suspend fun expr(e: Expr, safe: (String) -> Boolean): List<RegoException> {
        checkpoint()
        return when (val k = e.kind) {
            is TermExpr -> term(k.term, safe)
            is SomeIn -> listOfNotNull(k.key, k.value, k.collection).flatMap { term(it, safe) }
            is Every -> term(k.domain, safe) + closure(k.body, emptyList(), safe, safe.or { v -> listOfNotNull(k.key, k.value).any { v in allVars(it) } })
            is Not -> expr(k.expr, safe)
            is Block -> k.body.flatMap { expr(it, safe) }
            is Logic -> expr(k.left, safe) + expr(k.right, safe)
            is SomeDecl -> emptyList()
        } + e.with.flatMap { term(it.value, safe) }
    }

    /** The errors of [t]. The function does a checkpoint of the trampoline, so a deep term does not overflow the stack. */
    private suspend fun term(t: Term, safe: (String) -> Boolean): List<RegoException> {
        checkpoint()
        return when (t) {
            is Call -> if (t.op == TEMPLATE_STRING) parts(t, safe) else t.args.flatMap { term(it, safe) }
            is Ref -> term(t.head, safe) + t.path.flatMap { term(it, safe) }
            is ArrayTerm -> t.items.flatMap { term(it, safe) }
            is SetTerm -> t.items.flatMap { term(it, safe) }
            is ObjectTerm -> t.entries.flatMap { (k, v) -> term(k, safe) + term(v, safe) }
            is ArrayCompr -> closure(t.body, listOf(t.head), safe, safe)
            is SetCompr -> closure(t.body, listOf(t.head), safe, safe)
            is ObjectCompr -> closure(t.body, listOf(t.key, t.value), safe, safe)
            is Var, is Scalar, is TemplateString -> emptyList()
        }
    }

    /**
     * The errors of a closure: a comprehension with the [heads], or the body of `every`. Its own vars are [inner].
     * As in OPA, a template string of the closure that has an error stays in the closure. Then OPA examines it again
     * with the vars of the outer body ([outer]), so it can give more errors.
     */
    private suspend fun closure(body: Body, heads: List<Term>, outer: (String) -> Boolean, inner: (String) -> Boolean): List<RegoException> {
        val errors = check(body, heads, inner)
        return if (errors.isEmpty()) errors else errors + body.flatMap { expr(it, outer) } + heads.flatMap { term(it, outer) }
    }

    /**
     * The errors of the parts of the call of a template string. A part that is not a var is a set comprehension
     * `{x | x = part}` at the location of the part. The names of the vars that [Expansion] makes start with `$`. Only a
     * wildcard of the source has such a name too. A part that calls a [generative] builtin has only the error for the
     * call, without a location, as in OPA. If the vars of a part are bound, the check examines the template strings in
     * the closures of the part, for example `$"{ [y | y := $"{x}"] }"`.
     */
    private suspend fun parts(call: Call, safe: (String) -> Boolean): List<RegoException> =
        (call.args[0] as ArrayTerm).items.filterIsInstance<SetCompr>().flatMap { part ->
            val relation = calledBuiltin(part)?.takeIf { it in generative }
            if (relation != null) listOf(RegoException(RegoException.COMPILE, "illegal call to relation built-in '$relation' that may cause multiple outputs", null))
            else part.body.fold(mutableSetOf<String>()) { s, x -> safetyVars(x, s) }.filter { !safe(it) && (isWildcard(it) || !it.startsWith('$')) }.sorted()
                .map { RegoException(RegoException.COMPILE, "var ${displayName(it)} is undeclared", part.location) }
                .ifEmpty { closure(part.body, emptyList(), safe, safe) }
        }

    /**
     * The name of the function that the [part] of a template string calls, or null if the part is not a call. The last
     * expression of the part is `x = term`. If the term was a nested call, it moved into an expression of its own before,
     * with the term as its output (see [Moves]).
     */
    private fun calledBuiltin(part: SetCompr): String? {
        val term = ((part.body.last().kind as? TermExpr)?.term as? Call)?.args?.getOrNull(1)
        val call = term as? Call ?: part.body.firstNotNullOfOrNull { e -> ((e.kind as? TermExpr)?.term as? Call)?.takeIf { it.args.lastOrNull() == term } }
        return call?.opName
    }
}
