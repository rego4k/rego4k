package rego4k.ast.exprkinds

import rego4k.ast.traversals.equalNodes
import java.util.Objects
import rego4k.ast.*

/**
 * An expression of the form `left and right` or `left or right`. It succeeds if one operand (`or`) or both operands (`and`) succeed.
 * It binds no variables.
 * To use it, a module must have `import rego.v2`, `import future.keywords.and` or `import future.keywords.or`.
 *
 * ```rego
 * import rego.v2
 *
 * allow if input.admin or input.owner == input.user
 * # Logic.Or(Expr(TermExpr(input.admin)), Expr(TermExpr(equal(input.owner, input.user))))
 * ```
 *
 * Parentheses make a group, but not a [Block]:
 *
 * ```rego
 * allow if (a and b) or c
 * # Logic.Or(Expr(Logic.And(Expr(TermExpr(a)), Expr(TermExpr(b)))), Expr(TermExpr(c)))
 * ```
 *
 * Braces make a [Block] operand. Put the group inside a body, because a brace immediately after `if` starts the body:
 *
 * ```rego
 * allow if { { x; y } or z }
 * # Logic.Or(Expr(Block([TermExpr(x), TermExpr(y)])), Expr(TermExpr(z)))
 * ```
 */
sealed interface Logic : ExprKind {
    val left: Expr
    val right: Expr

    /** `left and right`: it succeeds one time if both operands have a solution. */
    data class And(override val left: Expr, override val right: Expr) : Logic {
        private val hash = Objects.hash(left, right) // The parts computed their hashes when they were made, so this needs no recursion.

        override fun equals(other: Any?) = other is And && equalNodes(this, other)
        override fun hashCode() = hash
    }

    /**
     * `left or right`: it succeeds one time if one or both operands have a solution.
     * If the left operand has a solution, the evaluator does not try the right operand.
     */
    data class Or(override val left: Expr, override val right: Expr) : Logic {
        private val hash = Objects.hash(left, right) // The parts computed their hashes when they were made, so this needs no recursion.

        override fun equals(other: Any?) = other is Or && equalNodes(this, other)
        override fun hashCode() = hash
    }
}
