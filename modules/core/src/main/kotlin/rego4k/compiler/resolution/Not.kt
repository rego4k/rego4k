package rego4k.compiler.resolution

import rego4k.ast.Body
import rego4k.ast.Expr
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.*
import rego4k.ast.traversals.compareTerms
import rego4k.optins.Rego4kVolatile

// The rewrite of `not`, as OPA does it: `expandExpr` and `rewriteDynamics` in `v1/ast/compile.go`.
// OPA evaluates some terms of a `not` of one term before the `not`. A new expression binds each of these terms to
// a new var. The new expressions are not negated, and they have the `with` modifiers of the `not`.
// Thus, if one of these terms is undefined, the body fails, and the `not` does not succeed.
//
// A module that enables `not { }` makes a `not` node in OPA's AST. OPA does not rewrite a `not` node ([Resolver.notBodies]).

/**
 * Returns the expressions that bind each call in the operands of the `not` [e], then [e] with these calls replaced
 * by their output vars. This is OPA's `expandExpr`. It comes before the safety check, so a call can bind the vars of
 * its operands.
 *
 * ```rego
 * not count(input.xs) > 1      # count(input.xs, $local0); not gt($local0, 1)
 * not [input.x][0]             # $local0 = [input.x]; not $local0[0]
 * ```
 */
@Rego4kVolatile fun Resolver.expandNot(e: Expr): Body = rewriteNot(e) { term, before ->
    /**
     * OPA's `expandExprTerm`: each call becomes an expression with an output var. A composite or call head of a ref
     * becomes a var. It is deep-recursive, so a deep term, for example a chain of 10000 operators, does not overflow the stack.
     */
    val expand = DeepRecursiveFunction<Term, Term> { t ->
        when (t) {
            is Call -> {
                val args = t.args.map { callRecursive(it) }
                newVar().also { v -> before += Expr(TermExpr(Call(t.op, args + v, t.location)), e.with, e.location) }
            }
            is Ref -> {
                val head = callRecursive(t.head)
                Ref(if (head is Var) head else bind(head, e, before), t.path.map { callRecursive(it) })
            }
            is ArrayTerm -> ArrayTerm(t.items.map { callRecursive(it) })
            is SetTerm -> SetTerm(t.items.map { callRecursive(it) })
            is ObjectTerm -> ObjectTerm(t.entries.map { (k, v) -> callRecursive(k) to callRecursive(v) })
            else -> t
        }
    }
    if (term is Call) Call(term.op, term.args.map { expand(it) }, term.location) else expand(term)
}

/**
 * Returns the expressions that bind each ref and comprehension in the operands of the `not` [e], and each ref in the
 * path of a ref operand. Then returns [e] with these terms replaced by their vars. This is OPA's `rewriteDynamics`.
 * It comes after the safety check, so these refs do not bind vars for the safety check.
 *
 * ```rego
 * not input.x < 5              # $local0 = input.x; not lt($local0, 5)
 * not data.d[input.k]          # $local0 = input.k; not data.d[$local0]
 * ```
 *
 * In a module, OPA first changes `a == b` to the unification `a = b` (its `RewriteEquals` stage, see [order]). Its
 * compiler of queries has no such stage. Thus in a rule, the refs of `not a == b` stay in the `not`, and in a query they do not:
 * ```rego
 * not input.x == 1             # in a rule: not eq(input.x, 1), true if input.x is undefined
 *                              # in a query: $local0 = input.x; not equal($local0, 1), undefined if input.x is undefined
 * ```
 */
@Rego4kVolatile fun Resolver.hoistNotRefs(e: Expr): Body = rewriteNot(e) { term, before ->
    /** OPA's `rewriteDynamicsOne`: each ref and comprehension becomes a var. It is deep-recursive, so a deep term does not overflow the stack. */
    val dynamics = DeepRecursiveFunction<Term, Term> { t ->
        when (t) {
            is Ref -> bind(Ref(t.head, t.path.map { callRecursive(it) }), e, before)
            is ArrayTerm -> ArrayTerm(t.items.map { callRecursive(it) })
            // As in OPA, the items of a set and the entries of an object move in the order of their terms.
            is SetTerm -> SetTerm(t.items.sortedWith(::compareTerms).map { callRecursive(it) })
            is ObjectTerm -> ObjectTerm(t.entries.sortedWith { a, b -> compareTerms(a.first, b.first) }.map { (k, v) -> callRecursive(k) to callRecursive(v) })
            is ArrayCompr, is SetCompr, is ObjectCompr -> bind(t, e, before)
            // `input` and `data` alone are refs in OPA.
            is Var -> if (t.name == "input" || t.name == "data") bind(t, e, before) else t
            else -> t
        }
    }

    /** OPA's `rewriteDynamicsInTerm`: an operand that is a ref or a comprehension stays. The refs in the path of a ref become vars. */
    fun dynamicsIn(t: Term): Term = when (t) {
        is Ref -> Ref(t.head, t.path.map { dynamics(it) })
        is ArrayCompr, is SetCompr, is ObjectCompr -> t
        else -> dynamics(t)
    }
    if (term is Call) {
        val equality = term.opName == "eq" || term.opName == "assign"
        Call(term.op, term.args.map { if (equality) dynamicsIn(it) else dynamics(it) }, term.location)
    } else dynamicsIn(term)
}

/**
 * If [e] is a `not` of one term, and the module does not enable `not { }`, gives the term to [rewrite].
 * [rewrite] adds expressions to its second argument and returns the new term. Returns these expressions, then [e] with the new term.
 */
private fun Resolver.rewriteNot(e: Expr, rewrite: (Term, MutableList<Expr>) -> Term): Body {
    val not = e.kind as? Not
    val term = (not?.expr?.kind as? TermExpr)?.term
    if (term == null || notBodies) return listOf(e)
    val before = mutableListOf<Expr>()
    val rewritten = rewrite(term, before)
    return before + e.copy(kind = Not(not.expr.copy(kind = TermExpr(rewritten))))
}

/**
 * Adds `v = t` to [before], with the `with` modifiers of [e], for a new var `v`. Returns `v`. OPA marks the expression as
 * generated.
 */
private fun Resolver.bind(t: Term, e: Expr, before: MutableList<Expr>): Var = newVar().also { v ->
    before += Expr(TermExpr(Call(Ref(Var("eq"), emptyList()), listOf(v, t), e.location)), e.with, e.location, generated = true)
}
