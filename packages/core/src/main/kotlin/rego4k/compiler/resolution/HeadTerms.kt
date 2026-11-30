package rego4k.compiler.resolution

import rego4k.ast.Expr
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.sources.Location
import rego4k.ast.terms.*

/**
 * The terms of a rule head or a comprehension head that move into the body, as OPA does (`rewriteRefsInHead`,
 * `rewriteExprTermsInHead` and `rewriteComprehensionTerms` in `v1/ast/compile.go`). For each term, [body] gets
 * an expression `$headN = term`, and the head gets the new var `$headN`.
 * Thus the safety order of the body can use the vars that these terms bind.
 *
 * ```rego
 * r[k] := data.d[k]                # r[k] := $head0 if { $head0 = data.d[k] }: the ref binds k
 * {x: data.d.c[x] | x[0] = 1}      # {x: $head1 | x[0] = 1; $head1 = data.d.c[x]}
 * ```
 */
internal class HeadTerms(private val names: UniqueNames, private val location: Location?) {
    /** The expressions to add at the end of the body. */
    val body = mutableListOf<Expr>()

    /** Moves [t] into the body, and returns its new var. */
    fun move(t: Term): Var = Var("\$head${names.next()}").also { v ->
        body += Expr(TermExpr(Call(Ref(Var("eq"), emptyList()), listOf(v, t), location)), location = location)
    }

    /** Moves [t] into the body if it has a ref, a call, a comprehension or a template string. Returns the term for the head. */
    fun moveIfEvaluated(t: Term): Term = if (needsEvaluation(t)) move(t) else t

    private fun needsEvaluation(t: Term): Boolean = when (t) {
        is Var, is Scalar -> false
        is ArrayTerm -> t.items.any(::needsEvaluation)
        is SetTerm -> t.items.any(::needsEvaluation)
        is ObjectTerm -> t.entries.any { (k, v) -> needsEvaluation(k) || needsEvaluation(v) }
        else -> true
    }
}
