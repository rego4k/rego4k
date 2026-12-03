package rego4k.compiler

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
import rego4k.compiler.resolution.UniqueNames
import rego4k.optins.Rego4kVolatile
import rego4k.values.Bool

/**
 * The rewrite of a query that OPA's `rego` package does before the compiler examines it (`rewriteQueryToCaptureValue`).
 * Each expression that is a term, or a call without an output argument, gets a var that captures its value. If the
 * query has more than one expression, or iterates (see [iterates]), an expression of each such var comes after the
 * query. It checks the captured value: `false` gives no result.
 *
 * The compiler orders the query for safety with these expressions. Thus a check comes after the pass that binds its
 * var, and before the expressions of later passes, as in OPA. A captured `false` stops the query at its check, and the
 * errors of the expressions after the check do not occur.
 *
 * ```rego
 * false; y = 1 / x; x = 0     # false = $_q0; y = 1 / x; x = 0; $_q0
 *                             # The order is: false = $_q0; x = 0; $_q0; y = 1 / x. Thus 1 / 0 does not occur.
 * ```
 *
 * [arity] gives the number of args of a function by its full name. [generative] are the names of the builtins that give
 * many results.
 */
@Rego4kVolatile class QueryCaptures(private val arity: (String) -> Int?, private val generative: Set<String>, private val names: UniqueNames) {

    /**
     * The [body] of a query with a var that captures the value of each expression, and the checks of the vars if the
     * query [checks] them. If the query has one expression, [value] is the term of its value, as OPA's `rego` package
     * gives it (`ExpressionValue`): the var that captures the value, or `true` if the expression captures none, for
     * example `x = 1`. If the query has more expressions, [value] is null.
     */
    class Captured(val body: Body, val value: Term?)

    /** [query] with a var that captures the value of each expression, and with the checks of the vars if [checks] is true. */
    fun captured(query: Body): Captured {
        val captured = query.map(::captured)
        val checks = if (checks(query)) captured.mapNotNull { (e, v) -> v?.let { Expr(TermExpr(it), location = e.location) } } else emptyList()
        val value = captured.singleOrNull()?.let { (_, v) -> v ?: Scalar(Bool.TRUE) }
        return Captured(captured.map { it.first } + checks, value)
    }

    /** True if OPA checks the captured values of [query]: it has more than one expression, or it iterates. */
    fun checks(query: Body): Boolean = query.size > 1 || iterates(query)

    /**
     * [e] with a new var that captures its value. A term `t` becomes `t = $_q0`. A call without an output argument gets
     * the output argument `$_q0`. Thus the var is an output of the expression in the safety check, as in OPA. As in OPA,
     * the var is a wildcard: if the expression is unsafe, the var is unsafe too, and the error is "var _ is unsafe".
     *
     * ```rego
     * [1 | data.d[x]] < input[x]      # lt([1 | data.d[x]], input[x], $_q0): the closure can use x of the same expression
     * ```
     */
    private fun captured(e: Expr): Pair<Expr, Var?> {
        val t = (e.kind as? TermExpr)?.term ?: return e to null
        val capture = Var("\$_q${names.next()}")
        return when {
            t !is Call -> e.copy(kind = TermExpr(Call(Ref(Var("eq"), emptyList()), listOf(t, capture), null))) to capture
            t.opName != "eq" && t.opName != "assign" && arity(t.opName) == t.args.size -> e.copy(kind = TermExpr(t.copy(args = t.args + capture))) to capture
            else -> e to null
        }
    }

    /**
     * True if [query] can give more than one solution, as OPA's `rego` package sees it (`iteration`): a ref has a var
     * after its head, or a call calls a builtin of [generative]. The check does not enter comprehensions.
     */
    private fun iterates(query: Body): Boolean {
        // The terms and the expressions that the check must visit. A loop with a stack, so a deep term does not overflow the stack.
        val pending = ArrayDeque<Any>(query)
        while (pending.isNotEmpty()) {
            when (val node = pending.removeLast()) {
                is Ref -> if (node.path.any { it is Var } || (node.path.all { it is Scalar } && refToName(node) in generative)) return true else { pending.add(node.head); pending.addAll(node.path) }
                is Call -> { pending.add(node.op); pending.addAll(node.args) }
                is ArrayTerm -> pending.addAll(node.items)
                is SetTerm -> pending.addAll(node.items)
                is ObjectTerm -> node.entries.forEach { (k, v) -> pending.add(k); pending.add(v) }
                is TemplateString -> node.parts.forEach { if (it is Term || it is Expr) pending.add(it) }
                is Expr -> {
                    when (val k = node.kind) {
                        is TermExpr -> pending.add(k.term)
                        is SomeIn -> pending.addAll(listOfNotNull(k.key, k.value, k.collection))
                        is Every -> { pending.addAll(listOfNotNull(k.key, k.value, k.domain)); pending.addAll(k.body) }
                        is Block -> pending.addAll(k.body)
                        is Not -> pending.add(k.expr)
                        is Logic -> { pending.add(k.left); pending.add(k.right) }
                        is SomeDecl -> {}
                    }
                    node.with.forEach { pending.add(it.target); pending.add(it.value) }
                }
            }
        }
        return false
    }
}
