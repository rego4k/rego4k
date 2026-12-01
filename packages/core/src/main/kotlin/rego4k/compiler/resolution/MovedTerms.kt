package rego4k.compiler.resolution

import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.sources.Location
import rego4k.ast.terms.*
import rego4k.ast.traversals.compareTerms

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
 *
 * The nested calls of an expression move too (see [moveNestedCalls]).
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

/**
 * Moves each call that is nested in the term of the expression [e] into an expression of its own before [e], as OPA
 * does (`expandExpr`). The new expression gives the value of the call to a new var, and the var takes the place of the
 * call. Thus the evaluator evaluates a chain of operators, for example `1 + 1 + ... + 1`, one expression at a time in
 * the loop of the body, not with a nested call for each operator.
 *
 * The calls move in the order in which the evaluator evaluates them in place (see `evalList`): the args of a call before
 * the call, from left to right, and the items of a set and the entries of an object in OPA's order of terms. Thus the
 * order of the evaluation and of the errors does not change. The new expressions have the `with` modifiers of [e].
 *
 * The calls stay in place in a term with a call in a ref, or with a template string. The vars of a ref path can bind
 * the args of a call in the path. A template string is a call in OPA, but the evaluator evaluates it in place. If only
 * the other calls moved, the order of the calls would change. The arguments of `print` are closures (see
 * [printArgsInClosures]), so their calls move into the bodies of the closures.
 *
 * ```rego
 * x := 1 + 2 * 3          # mul(2, 3, $local0); plus(1, $local0, $local1); x := $local1
 * count(input.xs) > 0     # count(input.xs, $local0); gt($local0, 0)
 * input.a[count(x)] > 0   # no change: a call is in a ref path
 * ```
 */
internal fun Resolver.moveNestedCalls(e: Expr): Body {
    val term = (e.kind as? TermExpr)?.term ?: return listOf(e)
    if (keepsCallsInPlace(term)) return listOf(e)
    val before = mutableListOf<Expr>()
    val move = DeepRecursiveFunction<Term, Term> { t ->
        when (t) {
            is Call -> {
                val args = t.args.map { callRecursive(it) }
                newVar().also { v -> before += Expr(TermExpr(Call(t.op, args + v, t.location)), e.with, e.location) }
            }
            is ArrayTerm -> ArrayTerm(t.items.map { callRecursive(it) })
            is SetTerm -> SetTerm(t.items.sortedWith(::compareTerms).map { callRecursive(it) })
            is ObjectTerm -> ObjectTerm(t.entries.sortedWith { a, b -> compareTerms(a.first, b.first) }.map { (k, v) -> callRecursive(k) to callRecursive(v) })
            else -> t
        }
    }
    val moved = if (term is Call) Call(term.op, term.args.map { move(it) }, term.location) else move(term)
    return if (before.isEmpty()) listOf(e) else before + e.copy(kind = TermExpr(moved))
}

/** True if [term] has a template string, or a call in a ref, outside closures. See [moveNestedCalls]. */
private fun keepsCallsInPlace(term: Term): Boolean = DeepRecursiveFunction<Pair<Term, Boolean>, Boolean> { (t, inRef) ->
    when (t) {
        is TemplateString -> true
        is Call -> inRef || t.args.any { callRecursive(it to false) }
        is Ref -> callRecursive(t.head to true) || t.path.any { callRecursive(it to true) }
        is ArrayTerm -> t.items.any { callRecursive(it to inRef) }
        is SetTerm -> t.items.any { callRecursive(it to inRef) }
        is ObjectTerm -> t.entries.any { (k, v) -> callRecursive(k to inRef) || callRecursive(v to inRef) }
        is Var, is Scalar, is ArrayCompr, is SetCompr, is ObjectCompr -> false
    }
}(term to false)
