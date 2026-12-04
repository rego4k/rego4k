package rego4k.compiler.checks.safevars

import rego4k.ast.Body
import rego4k.ast.Expr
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
import rego4k.compiler.resolution.UniqueNames
import rego4k.compiler.typecheck.REWRITTEN_TERM_ORDER
import rego4k.optins.Rego4kVolatile

/**
 * OPA's rewrite of the dynamic terms (`rewriteDynamics` in `v1/ast/compile.go`). OPA does it after the safety check and
 * before the type checker, on the body in the order of [UnsafeVars]. Each ref and each comprehension in an argument of a
 * call, or in a composite, moves into an expression of its own before the expression: `f(data.x)` becomes
 * `$d0 = data.x; f($d0)`. `input` and `data` alone are refs too. The new expression has the `with` modifiers of the
 * expression. An operand of `=` that is a ref or a comprehension stays, but the refs in its path move.
 *
 * Thus the type checker gives the new var the type of the term. If the type of the term is unknown (for example the
 * type of an empty set), the var gets the type any, as in OPA. [subjects] gives the term of each new var, for the messages.
 * The refs of a set term or an object term move in OPA's order of terms after the rewrites ([REWRITTEN_TERM_ORDER]).
 *
 * In a module, OPA first changes `a == b` to `a = b` (its stage `RewriteEquals`). Thus if [equalsAsUnification] is true,
 * an operand of `==` that is a ref stays too:
 * ```rego
 * r if true == data.p.s     # in a module: the ref stays, and the type checker unifies its type with boolean
 * ```
 */
@Rego4kVolatile class DynamicTerms(private val names: UniqueNames, private val equalsAsUnification: Boolean) {
    val subjects = HashMap<String, Term>()

    /** [body] with its dynamic terms moved. */
    fun body(body: Body): Body = Trampoline.run { exprs(body) }

    /** The expressions of [body] with their dynamic terms moved. */
    private suspend fun exprs(body: Body): Body {
        checkpoint()
        return body.flatMap { expr(it) }
    }

    private suspend fun expr(e: Expr): List<Expr> {
        checkpoint()
        val before = mutableListOf<Expr>()
        val kind = when (val k = e.kind) {
            is TermExpr -> TermExpr(term(e, k.term, before))
            is Not -> when (val inner = k.expr.kind) {
                is Block -> Not(k.expr.copy(kind = Block(exprs(inner.body))))
                is TermExpr -> Not(k.expr.copy(kind = TermExpr(term(e, inner.term, before))))
                else -> k
            }
            is Every -> Every(k.key, k.value, one(e, k.domain, before), exprs(k.body))
            is Block -> Block(exprs(k.body))
            is Logic -> {
                suspend fun operand(op: Expr) = (op.kind as? Block)?.let { op.copy(kind = Block(exprs(it.body))) }
                    ?: expr(op).let { if (it.size == 1) it.single() else Expr(Block(it), location = op.location, generated = true) }
                when (k) {
                    is Logic.And -> Logic.And(operand(k.left), operand(k.right))
                    is Logic.Or -> Logic.Or(operand(k.left), operand(k.right))
                }
            }
            is SomeIn, is SomeDecl -> k
        }
        return before + e.copy(kind = kind)
    }

    /** The term of an expression: the operands of `=` and `:=` (`rewriteDynamicsEqExpr`), the args of a call, or one term. */
    private suspend fun term(e: Expr, t: Term, before: MutableList<Expr>): Term = when {
        t is Call && (t.opName == "eq" || t.opName == "assign" || (equalsAsUnification && t.opName == "equal")) && t.args.size == 2 ->
            Call(t.op, t.args.map { inTerm(e, it, before) }, t.location)
        t is Call -> Call(t.op, t.args.map { one(e, it, before) }, t.location)
        else -> inTerm(e, t, before)
    }

    /** OPA's `rewriteDynamicsInTerm`: a ref or a comprehension stays, but the refs in its path and its body move. */
    private suspend fun inTerm(e: Expr, t: Term, before: MutableList<Expr>): Term = when (t) {
        is Ref -> Ref(t.head, t.path.map { one(e, it, before) })
        is ArrayCompr -> t.copy(body = exprs(t.body))
        is SetCompr -> t.copy(body = exprs(t.body))
        is ObjectCompr -> t.copy(body = exprs(t.body))
        else -> one(e, t, before)
    }

    /**
     * OPA's `rewriteDynamicsOne`: each ref and each comprehension moves into an expression of its own. The function does
     * a checkpoint of the trampoline, so a deep term does not overflow the stack.
     */
    private suspend fun one(e: Expr, t: Term, before: MutableList<Expr>): Term {
        checkpoint()
        return when (t) {
            is Ref -> bind(e, Ref(t.head, t.path.map { one(e, it, before) }), t, before)
            is ArrayTerm -> ArrayTerm(t.items.map { one(e, it, before) })
            is SetTerm -> SetTerm(t.items.sortedWith(REWRITTEN_TERM_ORDER).map { one(e, it, before) })
            is ObjectTerm -> ObjectTerm(t.entries.sortedWith { a, b -> REWRITTEN_TERM_ORDER.compare(a.first, b.first) }.map { (k, v) -> one(e, k, before) to one(e, v, before) })
            is ArrayCompr -> bind(e, t.copy(body = exprs(t.body)), t, before)
            is SetCompr -> bind(e, t.copy(body = exprs(t.body)), t, before)
            is ObjectCompr -> bind(e, t.copy(body = exprs(t.body)), t, before)
            // `input` and `data` alone are refs in OPA.
            is Var -> if (t.name in UnsafeVars.RESERVED) bind(e, Ref(t, emptyList()), t, before) else t
            is Scalar, is Call, is TemplateString -> t
        }
    }

    /** Adds `$dN = t` with the `with` modifiers of [e] to [before], and returns `$dN`. [subject] is the term of the source. */
    private fun bind(e: Expr, t: Term, subject: Term, before: MutableList<Expr>): Var = Var("\$d${names.next()}").also { v ->
        subjects[v.name] = subject
        before += Expr(TermExpr(Call(Ref(Var("eq"), emptyList()), listOf(v, t), e.location)), e.with, e.location)
    }
}
