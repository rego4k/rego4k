package rego4k.compiler.resolution

import rego4k.ast.Expr
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.sources.Location
import rego4k.ast.terms.*

/**
 * The terms that move into expressions of their own, as OPA does: the terms of a rule head or a comprehension head
 * (`rewriteRefsInHead`, `rewriteExprTermsInHead` and `rewriteComprehensionTerms` in `v1/ast/compile.go`),
 * and the values of `with` modifiers (`rewriteWithModifiers`). For each term, [body] gets an expression
 * `$termN = term`, and the term becomes the new var `$termN`.
 * Thus the safety order of the body can use the vars that these terms bind.
 *
 * ```rego
 * r[k] := data.d[k]                # r[k] := $term0 if { $term0 = data.d[k] }: the ref binds k
 * {x: data.d.c[x] | x[0] = 1}      # {x: $term1 | x[0] = 1; $term1 = data.d.c[x]}
 * x = [x] with input as data.d[x]  # $term2 = data.d[x]; x = [x] with input as $term2
 * ```
 */
internal class MovedTerms(private val names: UniqueNames, private val location: Location?) {
    /** The expressions that bind the new vars. */
    val body = mutableListOf<Expr>()

    /** Moves [t] into an expression of its own, and returns its new var. */
    fun move(t: Term): Var = Var("\$term${names.next()}").also { v ->
        body += Expr(TermExpr(Call(Ref(Var("eq"), emptyList()), listOf(v, t), location)), location = location)
    }

    /** Moves [t] if it has a ref, a call, a comprehension or a template string. Returns the term to use in its place. */
    fun moveIfEvaluated(t: Term): Term = if (needsEvaluation(t)) move(t) else t

    /**
     * Moves each call and template string of [t] that is not in another one or in a closure, as OPA does (`expandExpr`).
     * OPA makes a template string a call. Returns [t] with the new vars in their places.
     *
     * ```rego
     * [count(x), data.d[x]]     # [$term0, data.d[x]]: $term0 = count(x)
     * ```
     */
    fun moveCalls(t: Term): Term = when (t) {
        is Call, is TemplateString -> move(t)
        is Ref -> Ref(moveCalls(t.head), t.path.map(::moveCalls))
        is ArrayTerm -> ArrayTerm(t.items.map(::moveCalls))
        is SetTerm -> SetTerm(t.items.map(::moveCalls))
        is ObjectTerm -> ObjectTerm(t.entries.map { (k, v) -> moveCalls(k) to moveCalls(v) })
        else -> t
    }

    private fun needsEvaluation(t: Term): Boolean = when (t) {
        is Var, is Scalar -> false
        is ArrayTerm -> t.items.any(::needsEvaluation)
        is SetTerm -> t.items.any(::needsEvaluation)
        is ObjectTerm -> t.entries.any { (k, v) -> needsEvaluation(k) || needsEvaluation(v) }
        else -> true
    }
}
