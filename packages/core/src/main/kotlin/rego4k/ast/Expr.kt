package rego4k.ast

import rego4k.ast.exprkinds.*
import rego4k.ast.sources.Location

/**
 * One expression of a [Body]. It holds:
 * - What the expression does ([kind]).
 * - Whether `not` negates the expression.
 * - Any `with` modifiers. While the evaluator evaluates the expression, these modifiers replace parts of `input`
 *   or `data`, or a function.
 *
 * ```rego
 * input.user == "alice"                # Expr(TermExpr(equal(input.user, "alice")))
 * not deny                             # Expr(TermExpr(deny), negated = true)
 * allow with input.user as "bob"       # Expr(TermExpr(allow), with = [With(input.user, "bob")])
 * not allow with data.admins as []     # Expr(TermExpr(allow), negated = true, with = [With(data.admins, ArrayTerm([]))])
 * ```
 */
data class Expr(
    val kind: ExprKind,
    /** `not expr`: if [kind] has no solution, the expression succeeds and binds no variables. */
    val negated: Boolean = false,
    /** The `with target as value` modifiers. The evaluator applies them in order. */
    val with: List<With> = emptyList(),
    val location: Location? = null,
)
