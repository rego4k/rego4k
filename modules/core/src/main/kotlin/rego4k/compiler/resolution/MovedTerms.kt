package rego4k.compiler.resolution

import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.sources.Location
import rego4k.ast.terms.*
import rego4k.ast.traversals.compareTerms
import rego4k.optins.Rego4kVolatile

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
@Rego4kVolatile class MovedTerms(private val names: UniqueNames, private val location: Location?) {
    /** The expressions that bind the new vars. */
    val body = mutableListOf<Expr>()

    /**
     * Moves [t] into an expression of its own, and returns its new var. The expression has the location of [t], or the
     * [location] of the rule or the expression if [t] has none. Thus a trace shows the source text of [t].
     * A call gives its value to the var as its output argument, as OPA does (`expandExprTerm`): `f(x)` becomes
     * `f(x, $term0)`, not `$term0 = f(x)`.
     */
    fun move(t: Term): Var = Var("\$term${names.next()}").also { v ->
        val at = t.location ?: location
        val term = if (t is Call) Call(t.op, t.args + v, at) else Call(Ref(Var("eq"), emptyList()), listOf(v, t), at)
        body += Expr(TermExpr(term), location = at)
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
    fun moveCalls(t: Term): Term = calls(t)

    /** The function of [moveCalls]. It is deep-recursive, so a deep term does not overflow the stack. */
    private val calls = DeepRecursiveFunction<Term, Term> { t ->
        when (t) {
            is Call, is TemplateString -> move(t)
            is Ref -> Ref(callRecursive(t.head), t.path.map { callRecursive(it) })
            is ArrayTerm -> ArrayTerm(t.items.map { callRecursive(it) })
            is SetTerm -> SetTerm(t.items.map { callRecursive(it) })
            is ObjectTerm -> ObjectTerm(t.entries.map { (k, v) -> callRecursive(k) to callRecursive(v) })
            else -> t
        }
    }

    /**
     * True if a term has a ref, a call, a comprehension or a template string. `input` and `data` alone are refs in OPA.
     * It is deep-recursive, so a deep term does not overflow the stack.
     */
    private val needsEvaluation = DeepRecursiveFunction<Term, Boolean> { t ->
        when (t) {
            is Var -> isRootDocument(t)
            is Scalar -> false
            is ArrayTerm -> t.items.any { callRecursive(it) }
            is SetTerm -> t.items.any { callRecursive(it) }
            is ObjectTerm -> t.entries.any { (k, v) -> callRecursive(k) || callRecursive(v) }
            else -> true
        }
    }
}

/**
 * Moves each call that is nested in the term of the expression [e] into an expression of its own before [e], as OPA
 * does (`expandExpr`). The new expression gives the value of the call to a new var, and the var takes the place of the
 * call. Thus the evaluator evaluates a chain of operators, for example `1 + 1 + ... + 1`, one expression at a time in
 * the loop of the body, not with a nested call for each operator.
 *
 * The calls move in the order in which the evaluator evaluates them in place (see `evalList`): the args of a call before
 * the call, from left to right, the head and the path of a ref from left to right, and the items of a set and the
 * entries of an object in OPA's order of terms. Thus the order of the evaluation and of the errors does not change.
 * The new expressions have the `with` modifiers of [e].
 *
 * A call in a ref path moves too, as in OPA (`expandExprRef`). If its args are not bound, the safety order puts the ref
 * first. Then the ref enumerates the keys for the var of the call, and the call checks each key. A template string is a
 * call in OPA (`internal.template_string`), so it moves as one term. Its parts are closures in OPA, so their calls stay
 * in them. The arguments of `print` are closures too (see [printArgsInClosures]), so their calls move into the bodies
 * of the closures.
 *
 * ```rego
 * x := 1 + 2 * 3          # mul(2, 3, $local0); plus(1, $local0, $local1); x := $local1
 * count(input.xs) > 0     # count(input.xs, $local0); gt($local0, 0)
 * z = input[z + 1]        # plus(z, 1, $local0); z = input[$local0]: the safety order puts the ref first
 * ```
 */
@Rego4kVolatile fun Resolver.moveNestedCalls(e: Expr): Body {
    val term = (e.kind as? TermExpr)?.term ?: return listOf(e)
    val before = mutableListOf<Expr>()
    fun moveCall(call: Call) { before += Expr(TermExpr(call), e.with, call.location ?: e.location) }
    val move = DeepRecursiveFunction<Term, Term> { t ->
        when (t) {
            is Call -> {
                val args = t.args.map { callRecursive(it) }
                newVar().also { v -> moveCall(Call(t.op, args + v, t.location)) }
            }
            is TemplateString -> newVar().also { v -> moveCall(Call(Ref(Var("eq"), emptyList()), listOf(v, t), t.location ?: e.location)) }
            is Ref -> Ref(callRecursive(t.head), t.path.map { callRecursive(it) })
            is ArrayTerm -> ArrayTerm(t.items.map { callRecursive(it) })
            is SetTerm -> SetTerm(t.items.sortedWith(::compareTerms).map { callRecursive(it) })
            is ObjectTerm -> ObjectTerm(t.entries.sortedWith { a, b -> compareTerms(a.first, b.first) }.map { (k, v) -> callRecursive(k) to callRecursive(v) })
            is Var, is Scalar, is ArrayCompr, is SetCompr, is ObjectCompr -> t
        }
    }
    val moved = if (term is Call) Call(term.op, term.args.map { move(it) }, term.location) else move(term)
    return if (before.isEmpty()) listOf(e) else before + e.copy(kind = TermExpr(moved))
}

/** True if [v] is `input` or `data`. OPA's AST has a ref for each of them, and a ref of a head or a `with` value moves. */
@Rego4kVolatile fun isRootDocument(v: Var): Boolean = v.name == "input" || v.name == "data"
