package rego4k.compiler.checks.safevars

import rego4k.ast.Expr
import rego4k.ast.With
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.*
import rego4k.ast.traversals.or
import rego4k.optins.Rego4kVolatile
import rego4k.compiler.checks.safevars.vars.outputVars

/**
 * The vars that the expressions of an expanded body bind, as OPA sees them before it moves terms into expressions of
 * their own (`outputVarsForBody` in OPA). [TemplateStrings] and [PrintCalls] use them, because OPA examines template
 * strings and `print` before it moves nested calls, `with` values and the heads of refs.
 *
 * [add] adds the expressions of the body in their order. An expression of [Moves.moved] is a part of the next expression
 * that is not moved. The bindings put the moved terms back into that expression ([restored]), and then add the vars that
 * it binds. Thus a var of a ref in one argument of a call can make another argument safe, as in OPA:
 *
 * ```rego
 * io.jwt.verify_eddsa(data.keys[t], object.get({}, t, 0), x)   # binds t and x
 * ```
 *
 * An expression that computes a term of the head of a rule ([Moves.detached], and not moved) binds no vars of the body.
 * [arity] gives the number of args of a function by its full name, or null for an unknown function.
 */
@Rego4kVolatile class Bindings(isSafe: (String) -> Boolean, private val arity: (String) -> Int?, private val moves: Moves) {
    private val bound = mutableSetOf<String>()
    private val moved = mutableListOf<Expr>()

    /** True for a var that is safe, or that an expression before the current expression binds. */
    val isBound = isSafe.or { it in bound }

    fun add(e: Expr) {
        if (e in moves.moved) {
            moved += e
            return
        }
        if (e !in moves.detached) bound += outputVars(restored(e), isBound, arity)
        moved.clear()
    }

    /**
     * The expression [e] with the terms that [Expansion] moved out of it into the [moved] expressions. A moved expression
     * is a call with its new output var as the last argument, or `$e0 = term`. The function restores only the terms
     * that [outputVars] reads: the term of the expression, the domain of `every` and the `with` values.
     */
    private fun restored(e: Expr): Expr {
        if (moved.isEmpty()) return e
        val terms = HashMap<String, Term>()
        val restore = DeepRecursiveFunction<Term, Term> { t ->
            when (t) {
                is Var -> terms[t.name] ?: t
                is Ref -> t.copy(head = callRecursive(t.head), path = t.path.map { callRecursive(it) })
                is ArrayTerm -> t.copy(items = t.items.map { callRecursive(it) })
                is SetTerm -> t.copy(items = t.items.map { callRecursive(it) })
                is ObjectTerm -> t.copy(entries = t.entries.map { (k, v) -> callRecursive(k) to callRecursive(v) })
                is Call -> t.copy(args = t.args.map { callRecursive(it) })
                // A closure has its own body, and no term of the expression around it moved into that body.
                is Scalar, is ArrayCompr, is SetCompr, is ObjectCompr, is TemplateString -> t
            }
        }
        for (m in moved) {
            val call = (m.kind as TermExpr).term as Call
            val target = call.args.first()
            if (call.opName == "eq" && call.args.size == 2 && target is Var) terms[target.name] = restore(call.args[1])
            else terms[(call.args.last() as Var).name] = call.copy(args = call.args.dropLast(1).map { restore(it) })
        }
        val kind = when (val k = e.kind) {
            is TermExpr -> TermExpr(restore(k.term))
            is Every -> k.copy(domain = restore(k.domain))
            else -> k
        }
        return e.copy(kind = kind, with = e.with.map { With(it.target, restore(it.value)) })
    }
}
