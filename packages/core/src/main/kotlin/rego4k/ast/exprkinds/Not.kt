package rego4k.ast.exprkinds

import rego4k.ast.traversals.equalNodes
import rego4k.ast.Expr

/**
 * `not expr`: it succeeds one time, with no bindings, if [expr] has no solution.
 * The `with` modifiers of a negated expression are on the outer [Expr]. Thus they apply to [expr].
 *
 * ```rego
 * not deny                             # Expr(Not(Expr(TermExpr(deny))))
 * not allow with data.admins as []     # Expr(Not(Expr(TermExpr(allow))), with = [With(data.admins, ArrayTerm([]))])
 * not { a; b }                         # Expr(Not(Expr(Block([TermExpr(a), TermExpr(b)])))): with `import rego.v2`
 * ```
 */
data class Not(val expr: Expr) : ExprKind {
    private val hash = expr.hashCode() // The parts computed their hashes when they were made, so this needs no recursion.

    override fun equals(other: Any?) = other is Not && equalNodes(this, other)
    override fun hashCode() = hash
}
