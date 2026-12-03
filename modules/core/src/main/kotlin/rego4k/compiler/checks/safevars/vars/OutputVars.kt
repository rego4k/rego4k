package rego4k.compiler.checks.safevars.vars

import rego4k.ast.Expr
import rego4k.ast.exprkinds.Block
import rego4k.ast.exprkinds.Every
import rego4k.ast.exprkinds.Logic
import rego4k.ast.exprkinds.Not
import rego4k.ast.exprkinds.SomeDecl
import rego4k.ast.exprkinds.SomeIn
import rego4k.ast.exprkinds.TermExpr
import rego4k.ast.terms.*
import rego4k.ast.traversals.walk
import rego4k.optins.Rego4kVolatile

/**
 * The vars that [e] binds when the vars for which [isSafe] is true are bound. A negated expression binds no vars, and
 * the vars of its `with` modifiers must be safe. [arity] gives the number of args of a function, or null for an unknown
 * function. The vars are safety vars of [e] (see [safetyVars]). The function gets the safe vars as a function, so that a
 * caller can add vars to them without a copy.
 */
@Rego4kVolatile fun outputVars(e: Expr, isSafe: (String) -> Boolean, arity: (String) -> Int?): Set<String> {
    if (e.with.any { !withVars(it).all(isSafe) }) return emptySet()
    return when (val k = e.kind) {
        is TermExpr -> {
            val t = k.term
            if (t is Call) when (t.opName) {
                "eq", "assign" -> equalityOutputs(t.args[0], t.args[1], isSafe, assignment = t.opName == "assign")
                else -> callOutputs(t, isSafe, arity)
            } else termOutputs(t, isSafe)
        }
        is Every -> termOutputs(k.domain, isSafe)
        is SomeDecl, is SomeIn, is Block, is Logic, is Not -> emptySet()
    }
}

/**
 * The vars that `a = b` or `a := b` binds (`outputVarsForExprEq` in OPA). The basis of the unification is the safe
 * vars and the outputs of the two terms, without the vars of [a] for an assignment. The function does not copy the safe vars,
 * so the cost depends only on the size of the expression.
 */
private fun equalityOutputs(a: Term, b: Term, isSafe: (String) -> Boolean, assignment: Boolean): Set<String> {
    val outputs = termOutputs(a, isSafe) + termOutputs(b, isSafe)
    val assigned = if (assignment) vars(a, VarWalk.SAFETY) else emptySet()
    val inBasis = { v: String -> (isSafe(v) || v in outputs) && v !in assigned }
    return (outputs.filter(inBasis) + Unifier(inBasis).apply { unify(a, b) }.unified).filterTo(mutableSetOf()) { !isSafe(it) }
}

private fun callOutputs(call: Call, isSafe: (String) -> Boolean, arity: (String) -> Int?): Set<String> {
    val n = arity(call.opName)?.takeIf { it >= 0 } ?: return emptySet()
    val output = termOutputs(call, isSafe)
    if (call.args.size <= n) return output
    val inputs = mutableSetOf<String>().also { s -> call.args.take(n).forEach { vars(it, VarWalk.ARGS, s) } }
    if (!inputs.all { it in output || isSafe(it) }) return emptySet()
    return output + mutableSetOf<String>().also { s -> call.args.drop(n).forEach { vars(it, VarWalk.ARGS, s) } }
}

/** The vars in the paths of refs that the evaluator enumerates: a ref with a safe head binds the vars of its path. */
private fun termOutputs(t: Term, isSafe: (String) -> Boolean): Set<String> {
    val out = mutableSetOf<String>()
    // Each term of the walk, and true if the vars of the path of an enclosing ref already have its pattern vars. Then the
    // pattern vars of its own path are in `out` too, so a ref nested 10000 levels deep in a path takes linear time.
    walk(t to false) { (part, covered) ->
        when (part) {
            // The walk does not enter a ref with an unsafe head, as in OPA.
            is Ref -> if (isRefSafe(part, isSafe)) {
                if (!covered) part.path.forEach { vars(it, VarWalk.PATTERN, out) }
                listOf(part.head to false) + part.path.map { it to true }
            } else emptyList()
            is ArrayTerm -> part.items.map { it to covered }
            is SetTerm -> part.items.map { it to covered }
            is ObjectTerm -> part.entries.flatMap { (k, v) -> listOf(k to false, v to covered) }
            is Call -> part.args.map { it to covered }
            else -> emptyList()
        }
    }
    return out
}

/** True if the head of [ref] is safe: the head is a safe var, or all the vars of the head are safe. */
@Rego4kVolatile fun isRefSafe(ref: Ref, isSafe: (String) -> Boolean): Boolean = when (val h = ref.head) {
    is Var -> isSafe(h.name)
    else -> vars(h, VarWalk.SAFETY).all(isSafe)
}
